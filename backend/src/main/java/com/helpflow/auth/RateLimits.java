package com.helpflow.auth;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class RateLimits {
    private static final DefaultRedisScript<Long> INCREMENT = new DefaultRedisScript<>("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then
                redis.call('EXPIRE', KEYS[1], 60)
            end
            return n
            """, Long.class);
    private final StringRedisTemplate redis;

    RateLimits(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean allow(String key, int limit) {
        long calls = redis.execute(INCREMENT, List.of("helpflow:rate:" + key));
        return calls <= limit;
    }
}
