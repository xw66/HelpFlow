package com.helpflow.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

@Service
class PolicyCatalog {
    private final BusinessMapper business;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    PolicyCatalog(BusinessMapper business, StringRedisTemplate redis, ObjectMapper json) {
        this.business = business;
        this.redis = redis;
        this.json = json;
    }

    List<BusinessMapper.RefundPolicy> forTenant(long tenant) {
        String key = "helpflow:policy:" + tenant;
        String cached = redis.opsForValue().get(key);
        try {
            if (cached != null) return json.readValue(cached, new TypeReference<>() {});
            var policies = business.policies(tenant);
            redis.opsForValue().set(key, json.writeValueAsString(policies), Duration.ofMinutes(5));
            return policies;
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("退款政策缓存数据不合法", failure);
        }
    }
}
