package com.helpflow.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

@Component
class ModelSecrets {
    private static final int NONCE_BYTES = 12;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    ModelSecrets(@Value("${helpflow.ai.settings-secret:${helpflow.auth.jwt-secret}}") String secret) {
        if (utf8(secret).length < 32) throw new IllegalStateException("模型设置加密密钥至少需要 32 字节");
        try {
            Mac derive = Mac.getInstance("HmacSHA256");
            derive.init(new SecretKeySpec(utf8(secret), "HmacSHA256"));
            key = new SecretKeySpec(derive.doFinal(utf8("helpflow/tenant-model-key/v1")), "AES");
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("无法初始化模型密钥加密", failure);
        }
    }

    String seal(long tenant, String endpoint, String apiKey) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        byte[] ciphertext = apply(Cipher.ENCRYPT_MODE, tenant, endpoint, nonce, utf8(apiKey));
        return Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length + ciphertext.length)
                .put(nonce).put(ciphertext).array());
    }

    String open(long tenant, String endpoint, String encrypted) {
        var bytes = ByteBuffer.wrap(Base64.getDecoder().decode(encrypted));
        byte[] nonce = new byte[NONCE_BYTES];
        bytes.get(nonce);
        byte[] ciphertext = new byte[bytes.remaining()];
        bytes.get(ciphertext);
        return new String(apply(Cipher.DECRYPT_MODE, tenant, endpoint, nonce, ciphertext), StandardCharsets.UTF_8);
    }

    private byte[] apply(int mode, long tenant, String endpoint, byte[] nonce, byte[] input) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(128, nonce));
            cipher.updateAAD(utf8(tenant + ":" + endpoint));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("无法处理模型 API 密钥", failure);
        }
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
