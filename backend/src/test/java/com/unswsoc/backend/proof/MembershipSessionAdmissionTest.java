package com.unswsoc.backend.proof;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.server.ResponseStatusException;

class MembershipSessionAdmissionTest {
    private final Clock clock = mock(Clock.class);
    private final Instant now = Instant.parse("2030-01-01T00:00:00Z");
    private final String namespace = "unswsoc:test:admission:" + UUID.randomUUID();
    private LettuceConnectionFactory connection;
    private StringRedisTemplate redis;

    @BeforeEach
    void connect() {
        var endpoint = new RedisStandaloneConfiguration(System.getenv().getOrDefault("REDIS_HOST", "localhost"),
                Integer.parseInt(System.getenv().getOrDefault("REDIS_PORT", "6379")));
        String password = System.getenv("REDIS_PASSWORD");
        if (password != null && !password.isEmpty()) {
            endpoint.setPassword(RedisPassword.of(password));
        }
        connection = new LettuceConnectionFactory(endpoint);
        connection.afterPropertiesSet();
        connection.start();
        redis = new StringRedisTemplate(connection);
        when(clock.millis()).thenReturn(now.toEpochMilli());
    }

    @AfterEach
    void removeOnlyOwnKeys() {
        try {
            var keys = redis.keys(namespace + ":*");
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        } finally {
            connection.destroy();
        }
    }

    @Test
    void simultaneousBackendInstancesCannotOverbookTheSharedProviderBudget() throws Exception {
        var first = admission("https://membership-verifier.example.test", 3);
        var second = admission("https://membership-verifier.example.test/", 3);
        var go = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(8)) {
            var results = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 8; i++) {
                var instance = i % 2 == 0 ? first : second;
                results.add(workers.submit(() -> {
                    go.await();
                    try {
                        instance.reserve();
                        return true;
                    } catch (ResponseStatusException refused) {
                        assertThat(refused.getStatusCode().value()).isEqualTo(429);
                        assertThat(refused.getHeaders().getFirst("Retry-After")).isEqualTo("240");
                        return false;
                    }
                }));
            }
            go.countDown();
            int accepted = 0;
            for (var result : results) {
                if (result.get()) {
                    accepted++;
                }
            }
            assertThat(accepted).isEqualTo(3);
        }
    }

    @Test
    void finishedAndAmbiguousSessionsStayCountedThroughTheOriginalRetentionBoundary() {
        var gate = admission("https://membership-verifier.example.test", 2);
        String completed = gate.reserve();
        gate.confirmed(completed, now.plusSeconds(120));
        gate.reserve(); // An unanswered POST can still have allocated a provider session.
        when(clock.millis()).thenReturn(now.plusSeconds(239).toEpochMilli());
        assertThatThrownBy(gate::reserve).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getHeaders().getFirst("Retry-After")).isEqualTo("1"));
        when(clock.millis()).thenReturn(now.plusSeconds(240).toEpochMilli());
        assertThat(gate.reserve()).isNotBlank();
    }

    @Test
    void providerCapacityBackoffIsSharedBoundedAndNotClearedByAnOlderSuccessfulPost() {
        var first = admission("https://membership-verifier.example.test", 80);
        var other = admission("https://membership-verifier.example.test", 80);
        String older = first.reserve();
        String ticket = first.reserve();
        assertThat(first.providerCapacity(ticket).getHeaders().getFirst("Retry-After")).isEqualTo("2");
        first.confirmed(older, now.plusSeconds(120));
        assertThatThrownBy(other::reserve).isInstanceOfSatisfying(ResponseStatusException.class, error -> {
            assertThat(error.getStatusCode().value()).isEqualTo(503);
            assertThat(error.getHeaders().getFirst("Retry-After")).isEqualTo("2");
        });
        Instant current = now;
        for (int delay : new int[] {4, 8, 16, 30, 30}) {
            current = current.plusSeconds(31);
            when(clock.millis()).thenReturn(current.toEpochMilli());
            var error = other.providerCapacity(other.reserve());
            assertThat(error.getHeaders().getFirst("Retry-After")).isEqualTo(Integer.toString(delay));
        }
    }

    @Test
    void anotherMembershipVerifierHasAnIndependentBudget() {
        admission("https://membership-verifier.example.test", 1).reserve();
        assertThat(admission("https://another-verifier.example.test", 1).reserve()).isNotBlank();
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 101})
    void refusesConfigurationBeyondThePinnedProviderLimit(int capacity) {
        assertThatThrownBy(() -> admission("https://membership-verifier.example.test", capacity))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private MembershipSessionAdmission admission(String url, int capacity) {
        var config = new MembershipProofProperties("credworks", url, "test-token", "membership", "membership_check",
                "https://membership-issuer.example.test/definitions/membership", "1", "SocietyMembershipCredential",
                "did:web:membership-issuer.example.test", "did:web:membership-verifier.example.test",
                "i".repeat(43), "v".repeat(43));
        return new MembershipSessionAdmission(redis, config, clock, namespace, capacity);
    }
}
