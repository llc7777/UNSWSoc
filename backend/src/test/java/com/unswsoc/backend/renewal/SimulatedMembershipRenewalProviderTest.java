package com.unswsoc.backend.renewal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/** The explicit simulator uses only a random test namespace in the dedicated test Redis. */
class SimulatedMembershipRenewalProviderTest {
    private final String namespace = "unswsoc:test:renewal-provider:" + UUID.randomUUID();
    private final MembershipRenewalProperties properties = new MembershipRenewalProperties("simulated", null, null, null, null, "");
    private LettuceConnectionFactory connection;
    private StringRedisTemplate redis;
    private Instant now;

    @BeforeEach
    void connect() {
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
        now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    }

    @Test
    void anotherInstanceAndRestartRetainTheSameHandoffAndCompletedReceipt() {
        var dispatch = dispatch();
        var first = provider(now);
        var second = provider(now);
        var handoff = first.create(dispatch);
        assertThat(second.create(dispatch)).isEqualTo(handoff);
        assertThat(handoff.simulated()).isTrue();
        assertThat(handoff.walletUri().getScheme()).isEqualTo("unswsoc-simulated-renewal");
        assertThat(second.poll(dispatch, handoff.providerRenewalId()).status()).isEqualTo(MembershipRenewalProvider.Status.PENDING);

        second.complete(handoff.providerRenewalId(), true);

        var restarted = provider(now.plusSeconds(1));
        var completed = restarted.poll(dispatch, handoff.providerRenewalId());
        assertThat(completed.status()).isEqualTo(MembershipRenewalProvider.Status.COMPLETED);
        assertThat(completed.predecessorRetired()).isTrue();
        assertThat(completed.simulated()).isTrue();
        assertThat(completed.successorIssuanceId()).matches("[A-Za-z0-9_-]{22}")
                .isNotEqualTo(dispatch.predecessorIssuanceId());
        restarted.complete(handoff.providerRenewalId(), true);
        assertThat(restarted.create(dispatch)).isEqualTo(handoff);
        assertThat(restarted.poll(dispatch, handoff.providerRenewalId())).isEqualTo(completed);
        assertThat(redis.opsForHash().entries(namespace + ":membership-renewal:{" + handoff.providerRenewalId() + "}").values())
                .doesNotContain(dispatch.idempotencyKey());
    }

    @Test
    void changedInputAndAnotherOperationCannotBorrowTheOriginalResult() {
        var original = dispatch();
        var provider = provider(now);
        var handoff = provider.create(original);
        var changed = new MembershipRenewalProvider.Dispatch(original.operationId(), original.idempotencyKey(),
                original.predecessorIssuanceId(), UUID.randomUUID(), original.societyId(), original.validFrom(), original.validUntil(),
                original.offerExpiresAt(), original.configurationFingerprint());
        assertThatThrownBy(() -> provider.create(changed)).hasMessage("RENEWAL_INPUT_CHANGED");
        assertThatThrownBy(() -> provider.poll(dispatch(), handoff.providerRenewalId())).hasMessage("PROVIDER_RESULT_INVALID");
        assertThat(provider.poll(original, handoff.providerRenewalId()).status()).isEqualTo(MembershipRenewalProvider.Status.PENDING);
    }

    @Test
    void expiryAndFailureCannotBeConvertedIntoSuccess() {
        var dispatch = dispatch();
        var handoff = provider(now).create(dispatch);
        var expired = provider(dispatch.offerExpiresAt());
        assertThat(expired.poll(dispatch, handoff.providerRenewalId()).status()).isEqualTo(MembershipRenewalProvider.Status.EXPIRED);
        assertThatThrownBy(() -> expired.complete(handoff.providerRenewalId(), true)).hasMessage("RENEWAL_SIMULATION_NOT_PENDING");

        var failedDispatch = dispatch();
        var current = provider(now);
        var failed = current.create(failedDispatch);
        current.complete(failed.providerRenewalId(), false);
        assertThat(current.poll(failedDispatch, failed.providerRenewalId()).status()).isEqualTo(MembershipRenewalProvider.Status.FAILED);
        assertThatThrownBy(() -> current.complete(failed.providerRenewalId(), true)).hasMessage("RENEWAL_SIMULATION_NOT_PENDING");
        assertThat(current.poll(failedDispatch, failed.providerRenewalId()).predecessorRetired()).isFalse();
    }

    private SimulatedMembershipRenewalProvider provider(Instant instant) {
        return new SimulatedMembershipRenewalProvider(properties, redis, namespace, Clock.fixed(instant, ZoneOffset.UTC));
    }

    private MembershipRenewalProvider.Dispatch dispatch() {
        return new MembershipRenewalProvider.Dispatch(UUID.randomUUID(), "i".repeat(43), "p".repeat(22), UUID.randomUUID(),
                UUID.randomUUID(), now, now.plusSeconds(31_536_000), now.plusSeconds(600), properties.fingerprint());
    }

    @AfterEach
    void removeOnlyTestKeys() {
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
