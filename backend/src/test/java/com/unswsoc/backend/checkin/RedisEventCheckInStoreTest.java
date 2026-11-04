package com.unswsoc.backend.checkin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.unswsoc.backend.proof.RedisMembershipProofStore;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Cross-instance request ownership and fencing against the dedicated test Redis. */
class RedisEventCheckInStoreTest {
    private final String namespace = "unswsoc:test:event-store:" + UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();
    private final UUID event = UUID.randomUUID();
    private LettuceConnectionFactory connection;
    private StringRedisTemplate redis;
    private RedisEventCheckInStore first;
    private RedisEventCheckInStore second;
    private Instant now;

    @BeforeEach
    void connectToDedicatedTestRedis() {
        var config = new RedisStandaloneConfiguration(System.getenv().getOrDefault("REDIS_HOST", "localhost"),
                Integer.parseInt(System.getenv().getOrDefault("REDIS_PORT", "6379")));
        String password = System.getenv("REDIS_PASSWORD");
        if (password != null && !password.isEmpty()) {
            config.setPassword(RedisPassword.of(password));
        }
        connection = new LettuceConnectionFactory(config);
        connection.afterPropertiesSet();
        connection.start();
        redis = new StringRedisTemplate(connection);
        first = new RedisEventCheckInStore(redis, namespace);
        second = new RedisEventCheckInStore(redis, namespace);
        now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    @Test
    void completedDecisionSurvivesAnotherInstanceAndItsSensitiveSessionFieldsAreRemoved() {
        String request = publish();
        var claim = first.claim(owner, event, request, "config", now);
        var result = admitted(request);
        assertThat(first.isCurrent(owner, event, request, "config", claim.fence(), now)).isTrue();

        assertThat(second.finish(owner, event, request, claim.fence(), "config", now, result)).isTrue();

        assertThat(new RedisEventCheckInStore(redis, namespace).completed(owner, event, request, "config"))
                .contains(result);
        assertThat(first.isCurrent(owner, event, request, "config", claim.fence(), now)).isFalse();
        assertThat(redis.opsForHash().entries(key()).keySet())
                .doesNotContain("remote", "capability", "membership", "outcome", "poller", "lease");
        assertThat(redis.opsForHash().entries(key()).values()).doesNotContain("private-capability", "remote-session");
    }

    @Test
    void completionAllowsTheNextAttendeeImmediatelyAndFencesEveryOperationOnTheOldRequest() {
        String original = publish();
        var claim = first.claim(owner, event, original, "config", now);
        assertThat(first.finish(owner, event, original, claim.fence(), "config", now, admitted(original))).isTrue();
        var next = second.start(owner, event, "config", now);
        assertThat(next.existing()).isNull();
        String replacement = UUID.randomUUID().toString();
        second.publish(owner, event, next.fence(), replacement, URI.create("urn:test:second"), now,
                now.plusSeconds(120), "new-session", "new-capability", now);

        assertThatThrownBy(() -> first.claim(owner, event, original, "config", now))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(first.finish(owner, event, original, claim.fence(), "config", now, admitted(original))).isFalse();
        assertThat(first.completed(owner, event, original, "config")).isEmpty();
        assertThat(first.start(owner, event, "config", now).existing().requestId()).isEqualTo(replacement);
    }

    @Test
    void ownerEventConfigurationAndGenericMembershipProofCannotBeSubstituted() {
        String request = publish();
        assertThatThrownBy(() -> second.claim(UUID.randomUUID(), event, request, "config", now))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> second.claim(owner, UUID.randomUUID(), request, "config", now))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(second.claim(owner, event, request, "changed", now).state()).isEqualTo("MODE_CHANGED");
        var generic = new RedisMembershipProofStore(redis, namespace);
        assertThatThrownBy(() -> generic.claim(owner, event, request, "config", now))
                .isInstanceOf(ResponseStatusException.class);
        var claim = first.claim(owner, event, request, "config", now);
        assertThat(second.finish(owner, event, request, claim.fence(), "changed", now, admitted(request))).isFalse();
        assertThat(first.finish(owner, event, request, claim.fence(), "config", now, admitted(request))).isTrue();
        assertThat(second.completed(owner, event, request, "changed")).isEmpty();
    }

    @Test
    void expiredLeaseCannotAdmitAndAnOldWorkerCannotOverwriteItsReplacement() {
        String request = publish();
        var old = first.claim(owner, event, request, "config", now);
        assertThat(second.claim(owner, event, request, "config", now).state()).isEqualTo("BUSY");
        Instant later = now.plusSeconds(16);
        assertThat(first.isCurrent(owner, event, request, "config", old.fence(), later)).isFalse();
        var replacement = second.claim(owner, event, request, "config", later);
        assertThat(first.finish(owner, event, request, old.fence(), "config", later, admitted(request))).isFalse();
        assertThat(first.release(owner, event, request, old.fence(), later, false)).isFalse();
        assertThat(second.isCurrent(owner, event, request, "config", replacement.fence(), later)).isTrue();
        assertThat(second.finish(owner, event, request, replacement.fence(), "config", later, admitted(request))).isTrue();
    }

    @Test
    void requestExpiryIsExclusiveAndRemovesSensitiveValuesBeforeRedisEviction() {
        String request = publish();
        var claim = first.claim(owner, event, request, "config", now.plusSeconds(119));
        assertThat(first.isCurrent(owner, event, request, "config", claim.fence(), now.plusSeconds(120))).isFalse();
        assertThat(second.claim(owner, event, request, "config", now.plusSeconds(120)).state()).isEqualTo("EXPIRED");
        assertThat(redis.opsForHash().entries(key()).keySet()).doesNotContain("remote", "capability", "membership", "outcome");
        assertThat(redis.getExpire(key(), TimeUnit.SECONDS)).isBetween(1L, 180L);
    }

    @Test
    void independentWorkersHaveOnlyOneActiveClaim() throws Exception {
        String request = publish();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<RedisMembershipProofStore.Claim>> futures = new ArrayList<>();
        try (var workers = Executors.newFixedThreadPool(8)) {
            for (int index = 0; index < 8; index++) {
                futures.add(workers.submit(() -> {
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    return second.claim(owner, event, request, "config", now);
                }));
            }
            start.countDown();
            List<RedisMembershipProofStore.Claim> claims = new ArrayList<>();
            for (var future : futures) {
                claims.add(future.get(10, TimeUnit.SECONDS));
            }
            assertThat(claims.stream().filter(claim -> "CLAIMED".equals(claim.state()))).hasSize(1);
            assertThat(claims.stream().filter(claim -> "BUSY".equals(claim.state()))).hasSize(7);
        } finally {
            start.countDown();
        }
    }

    private String publish() {
        String request = UUID.randomUUID().toString();
        var allocation = first.start(owner, event, "config", now);
        first.publish(owner, event, allocation.fence(), request, URI.create("urn:test:checkin"), now,
                now.plusSeconds(120), "remote-session", "private-capability", now);
        return request;
    }

    private EventCheckInResult admitted(String request) {
        return new EventCheckInResult(request, EventCheckInResult.Status.ADMITTED, null, false, now, "Attendee");
    }

    private String key() {
        return namespace + ":event-check-in:membership-proof:{" + owner + ":" + event + "}";
    }

    @AfterEach
    void removeOnlyThisTestsNamespace() {
        if (redis != null) {
            var keys = redis.keys(namespace + "*");
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        }
        if (connection != null) {
            connection.destroy();
        }
    }
}
