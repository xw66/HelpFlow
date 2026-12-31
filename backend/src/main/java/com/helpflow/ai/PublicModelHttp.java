package com.helpflow.ai;

import com.helpflow.common.ApiException;
import jakarta.annotation.PreDestroy;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.async.HttpAsyncClients;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.http.client.reactive.HttpComponentsClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;

@Component
class PublicModelHttp {
    private static final String DOMAIN = "(?:[a-z0-9-]+\\.)+[a-z][a-z0-9-]+";
    private final CloseableHttpClient blocking;
    private final HttpComponentsClientHttpConnector reactive;

    PublicModelHttp(@Value("${helpflow.ai.timeout}") Duration timeout) {
        var connect = ConnectionConfig.custom().setConnectTimeout(Timeout.ofSeconds(8))
                .setSocketTimeout(Timeout.of(timeout)).build();
        var requests = RequestConfig.custom().setConnectionRequestTimeout(Timeout.ofSeconds(5))
                .setResponseTimeout(Timeout.of(timeout)).build();
        // Both transports dial the addresses returned by this resolver, with TLS still checking the original hostname.
        var resolver = new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) throws UnknownHostException {
                if (!host.toLowerCase(Locale.ROOT).matches(DOMAIN)) throw new UnknownHostException("Invalid model host");
                var addresses = Arrays.stream(InetAddress.getAllByName(host))
                        .filter(Inet4Address.class::isInstance).toArray(InetAddress[]::new);
                if (addresses.length == 0 || Arrays.stream(addresses).anyMatch(address -> !isPublic(address))) {
                    throw new UnknownHostException("Model endpoint must use public IPv4 addresses");
                }
                return addresses;
            }

            @Override
            public String resolveCanonicalHostname(String host) {
                return host;
            }
        };
        blocking = HttpClients.custom().setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setDefaultConnectionConfig(connect).setDnsResolver(resolver).build())
                .setDefaultRequestConfig(requests).disableRedirectHandling().disableAutomaticRetries()
                .disableCookieManagement().build();
        reactive = new HttpComponentsClientHttpConnector(HttpAsyncClients.custom()
                .setConnectionManager(PoolingAsyncClientConnectionManagerBuilder.create()
                        .setDefaultConnectionConfig(connect).setDnsResolver(resolver).build())
                .setDefaultRequestConfig(requests).disableRedirectHandling().disableAutomaticRetries()
                .disableCookieManagement().build());
    }

    static String endpoint(String value) {
        URI uri;
        try {
            uri = URI.create(value.strip().replaceFirst("/+$", "").replaceFirst("/chat/completions$", ""));
        } catch (IllegalArgumentException invalid) {
            throw invalidEndpoint();
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || !uri.getHost().toLowerCase(Locale.ROOT).matches(DOMAIN) || uri.getPort() == 0 || uri.getPort() > 65535
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !uri.getRawPath().matches("(/[a-zA-Z0-9._~-]+)*") || !uri.normalize().equals(uri)) {
            throw invalidEndpoint();
        }
        String path = uri.getRawPath().isEmpty() ? "/v1" : uri.getRawPath();
        return "https://" + uri.getHost().toLowerCase(Locale.ROOT)
                + (uri.getPort() == -1 || uri.getPort() == 443 ? "" : ":" + uri.getPort()) + path;
    }

    private static ApiException invalidEndpoint() {
        return new ApiException(HttpStatus.BAD_REQUEST, "API 地址须为公网域名的 HTTPS 地址");
    }

    static boolean isPublic(InetAddress address) {
        if (!(address instanceof Inet4Address)) return false;
        byte[] ip = address.getAddress();
        int first = ip[0] & 255, second = ip[1] & 255, third = ip[2] & 255;
        return first != 0 && first != 10 && first != 127 && first < 224
                && !(first == 100 && second >= 64 && second <= 127)
                && !(first == 169 && second == 254)
                && !(first == 172 && second >= 16 && second <= 31)
                && !(first == 192 && (second == 168 || second == 0 && (third == 0 || third == 2) || second == 88 && third == 99))
                && !(first == 198 && (second == 18 || second == 19 || second == 51 && third == 100))
                && !(first == 203 && second == 0 && third == 113);
    }

    RestClient.Builder blocking() {
        return RestClient.builder().requestFactory(new HttpComponentsClientHttpRequestFactory(blocking));
    }

    WebClient.Builder reactive() {
        return WebClient.builder().clientConnector(reactive);
    }

    @PreDestroy
    void close() throws IOException {
        blocking.close(CloseMode.GRACEFUL);
        reactive.close();
    }
}
