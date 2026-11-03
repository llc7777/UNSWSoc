package com.unswsoc.backend.proof;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.server.ResponseStatusException;

class RedisMembershipProofStoreTest {
    @Test
    void allocationBindingFencingRetryModeChangeAndExpirySurviveSeparateInstances() {
        var config = new RedisStandaloneConfiguration(System.getenv().getOrDefault("REDIS_HOST", "localhost"),
                Integer.parseInt(System.getenv().getOrDefault("REDIS_PORT", "6379")));
        String password = System.getenv("REDIS_PASSWORD");
        if (password != null && !password.isEmpty()) {
            config.setPassword(RedisPassword.of(password));
        }
        var connection = new LettuceConnectionFactory(config);
        connection.afterPropertiesSet();
        connection.start();
        try {
            var redis = new StringRedisTemplate(connection);
            String namespace = "unswsoc:test:proof:" + UUID.randomUUID();
            var first = new RedisMembershipProofStore(redis, namespace);
            var second = new RedisMembershipProofStore(redis, namespace);
            UUID owner = UUID.randomUUID();
            UUID society = UUID.randomUUID();
            Instant now = Instant.now();
            String request = UUID.randomUUID().toString();
            var allocation = first.start(owner, society, "config", now);
            assertThatThrownBy(() -> second.start(owner, society, "config", now)).isInstanceOf(ResponseStatusException.class);
            first.publish(owner, society, allocation.fence(), request, URI.create("openid4vp://authorize?x=1"),
                    now, now.plusSeconds(120), "remote", "private-capability", now);
            assertThat(second.start(owner, society, "config", now).existing().requestId()).isEqualTo(request);
            assertThatThrownBy(() -> second.claim(UUID.randomUUID(), society, request, "config", now))
                    .isInstanceOf(ResponseStatusException.class);
            var old = first.claim(owner, society, request, "config", now);
            assertThat(second.claim(owner, society, request, "config", now).state()).isEqualTo("BUSY");
            var replacement = second.claim(owner, society, request, "config", now.plusSeconds(16));
            assertThat(first.release(owner, society, request, old.fence(), now.plusSeconds(16), false)).isFalse();
            assertThat(second.release(owner, society, request, replacement.fence(), now.plusSeconds(16), false)).isTrue();
            var retry = first.claim(owner, society, request, "config", now.plusSeconds(17));
            assertThat(retry.remote()).isEqualTo("remote");
            assertThat(retry.capability()).isEqualTo("private-capability");
            assertThat(first.release(owner, society, request, retry.fence(), now.plusSeconds(17), true)).isTrue();
            assertThat(first.claim(owner, society, request, "changed", now.plusSeconds(18)).state()).isEqualTo("MODE_CHANGED");
            var rotated = second.start(owner, society, "config", now.plusSeconds(18));
            assertThat(rotated.existing()).isNull();
            String next = UUID.randomUUID().toString();
            second.publish(owner, society, rotated.fence(), next, URI.create("openid4vp://authorize?new=1"),
                    now.plusSeconds(18), now.plusSeconds(138), "new-remote", "new-capability", now.plusSeconds(18));
            assertThatThrownBy(() -> first.claim(owner, society, request, "config", now.plusSeconds(19)))
                    .isInstanceOf(ResponseStatusException.class);
            assertThat(first.claim(owner, society, next, "config", now.plusSeconds(138)).state()).isEqualTo("EXPIRED");
        } finally {
            connection.destroy();
        }
    }
}
