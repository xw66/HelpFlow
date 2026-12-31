package com.helpflow.auth;

import com.helpflow.common.ApiException;
import com.helpflow.user.AccountMapper;
import com.helpflow.user.AccountMapper.Account;
import com.helpflow.user.Permission;
import com.helpflow.user.Role;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.Locale;

@Service
class Sessions {
    private static final Duration SESSION_TTL = Duration.ofHours(8);
    private final AccountMapper accounts;
    private final StringRedisTemplate redis;
    private final PasswordEncoder passwords;
    private final JwtEncoder encoder;
    private final RateLimits rates;
    private final String unknownAccountHash;

    Sessions(AccountMapper accounts, StringRedisTemplate redis, PasswordEncoder passwords, JwtEncoder encoder, RateLimits rates) {
        this.accounts = accounts;
        this.redis = redis;
        this.passwords = passwords;
        this.encoder = encoder;
        this.rates = rates;
        this.unknownAccountHash = passwords.encode(UUID.randomUUID().toString());
    }

    LoginResult login(String tenantCode, String username, String password) {
        String accountKey = "login:" + tenantCode + ":" + username.toLowerCase(Locale.ROOT);
        if (!rates.allow(accountKey, 20)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "此账号登录过于频繁，请稍后再试");
        }
        Account account = accounts.byLogin(tenantCode, username);
        String hash = account == null ? unknownAccountHash : account.passwordHash();
        boolean matches = password.getBytes(StandardCharsets.UTF_8).length <= 72 && passwords.matches(password, hash);
        if (!matches || account == null || !account.active()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "企业标识、账号或密码有误");
        }

        String sessionId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(SecurityConfig.ISSUER)
                .subject(Long.toString(account.id()))
                .id(sessionId)
                .claim("tenant", Long.toString(account.tenantId()))
                .claim("ver", account.authVersion())
                .issuedAt(now)
                .expiresAt(now.plus(SESSION_TTL))
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        Actor actor = actor(account, sessionId);
        redis.opsForValue().set(sessionKey(sessionId), "1", SESSION_TTL);
        return new LoginResult(token, SessionUser.from(actor));
    }

    AbstractAuthenticationToken authenticate(Jwt jwt) {
        String sessionId = jwt.getId();
        if (!Boolean.TRUE.equals(redis.hasKey(sessionKey(sessionId)))) {
            throw new InvalidBearerTokenException("会话无效");
        }
        Account account = accounts.byId(Long.parseLong(jwt.getClaimAsString("tenant")), Long.parseLong(jwt.getSubject()));
        int tokenVersion = ((Number) jwt.getClaims().get("ver")).intValue();
        if (account == null || !account.active() || account.authVersion() != tokenVersion) {
            throw new InvalidBearerTokenException("会话无效");
        }
        Actor actor = actor(account, sessionId);
        return UsernamePasswordAuthenticationToken.authenticated(actor, null, actor.permissions().stream()
                .map(permission -> new SimpleGrantedAuthority(permission.name())).toList());
    }

    void logout(Actor actor) {
        redis.delete(sessionKey(actor.sessionId()));
    }

    private Actor actor(Account account, String sessionId) {
        Set<Permission> permissions = Set.copyOf(accounts.permissions(account.tenantId(), account.roleId()));
        return new Actor(account.tenantId(), account.id(), account.tenantCode(), account.tenantName(),
                account.username(), account.displayName(), account.role(), permissions, sessionId);
    }

    private String sessionKey(String sessionId) {
        return "helpflow:session:" + sessionId;
    }

    record LoginResult(String token, SessionUser user) {}

    record SessionUser(long id, String tenantCode, String tenantName, String username, String displayName,
                       Role role, Set<Permission> permissions) {
        static SessionUser from(Actor actor) {
            return new SessionUser(actor.userId(), actor.tenantCode(), actor.tenantName(), actor.username(),
                    actor.displayName(), actor.role(), actor.permissions());
        }
    }
}
