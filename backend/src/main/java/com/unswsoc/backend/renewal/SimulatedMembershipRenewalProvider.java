package com.unswsoc.backend.renewal;

import java.net.URI;
import java.time.Clock;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import tools.jackson.databind.ObjectMapper;

/** Explicit test mode. Redis retains immutable input and terminal state across backend instances. */
public final class SimulatedMembershipRenewalProvider implements MembershipRenewalProvider {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DefaultRedisScript<Long> CREATE = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then
              if redis.call('HGET', KEYS[1], 'input') ~= ARGV[1] then return 0 end
              return 1
            end
            local now = tonumber(ARGV[5])
            if tonumber(ARGV[6]) > now or tonumber(ARGV[7]) <= now
              or tonumber(ARGV[2]) <= now or tonumber(ARGV[2]) > now + 600 then return -2 end
            redis.call('HSET', KEYS[1], 'input', ARGV[1], 'state', 'PENDING', 'expires', ARGV[2], 'successor', ARGV[3])
            redis.call('EXPIREAT', KEYS[1], ARGV[4])
            return 1
            """, Long.class);
    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> POLL = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'input') ~= ARGV[1] then return {'MISSING'} end
            local state = redis.call('HGET', KEYS[1], 'state')
            if state == 'PENDING' and tonumber(ARGV[2]) >= tonumber(redis.call('HGET', KEYS[1], 'expires')) then
              redis.call('HSET', KEYS[1], 'state', 'EXPIRED')
              state = 'EXPIRED'
            end
            return {state, redis.call('HGET', KEYS[1], 'successor')}
            """, List.class);
    private static final DefaultRedisScript<Long> COMPLETE = new DefaultRedisScript<>("""
            local state = redis.call('HGET', KEYS[1], 'state')
            if not state then return 0 end
            if state == ARGV[1] then return 1 end
            if state ~= 'PENDING' then return -1 end
            if tonumber(ARGV[2]) >= tonumber(redis.call('HGET', KEYS[1], 'expires')) then
              redis.call('HSET', KEYS[1], 'state', 'EXPIRED')
              return -1
            end
            redis.call('HSET', KEYS[1], 'state', ARGV[1])
            return 1
            """, Long.class);
    private final MembershipRenewalProperties properties;
    private final StringRedisTemplate redis;
    private final String namespace;
    private final Clock clock;

    public SimulatedMembershipRenewalProvider(MembershipRenewalProperties properties, StringRedisTemplate redis,
            String namespace, Clock clock) {
        this.properties = properties;
        this.redis = redis;
        this.namespace = namespace + ":membership-renewal";
        this.clock = clock;
    }

    @Override
    public boolean simulated() {
        return true;
    }

    @Override
    public boolean available() {
        return "simulated".equals(properties.mode());
    }

    @Override
    public String configurationFingerprint() {
        return properties.fingerprint();
    }

    @Override
    public Handoff create(Dispatch dispatch) {
        requireInput(dispatch);
        String id = providerId(dispatch);
        try {
            Long created = redis.execute(CREATE, List.of(key(id)), input(dispatch),
                    Long.toString(dispatch.offerExpiresAt().getEpochSecond()), successor(id),
                    Long.toString(dispatch.validUntil().plusSeconds(604_800).getEpochSecond()),
                    Long.toString(clock.instant().getEpochSecond()), Long.toString(dispatch.validFrom().getEpochSecond()),
                    Long.toString(dispatch.validUntil().getEpochSecond()));
            if (Long.valueOf(-2).equals(created)) {
                throw new UnavailableException("RENEWAL_OFFER_EXPIRED", false);
            }
            if (!Long.valueOf(1).equals(created)) {
                throw new UnavailableException("RENEWAL_INPUT_CHANGED", false);
            }
            return new Handoff(id, URI.create("unswsoc-simulated-renewal:" + id), dispatch.offerExpiresAt(), true);
        } catch (UnavailableException sanitized) {
            throw sanitized;
        } catch (RuntimeException unavailable) {
            throw new UnavailableException("RENEWAL_SIMULATOR_UNAVAILABLE", true);
        }
    }

    @Override
    public Receipt poll(Dispatch dispatch, String providerRenewalId) {
        requireInput(dispatch);
        if (!providerId(dispatch).equals(providerRenewalId)) {
            throw new UnavailableException("PROVIDER_RESULT_INVALID", false);
        }
        try {
            List<?> values = redis.execute(POLL, List.of(key(providerRenewalId)), input(dispatch),
                    Long.toString(clock.instant().getEpochSecond()));
            return switch ((String) values.getFirst()) {
                case "PENDING" -> new Receipt(Status.PENDING, null, false, true, null);
                case "COMPLETED" -> new Receipt(Status.COMPLETED, (String) values.get(1), true, true, null);
                case "FAILED" -> new Receipt(Status.FAILED, null, false, true, "SIMULATED_RENEWAL_FAILED");
                case "EXPIRED" -> new Receipt(Status.EXPIRED, null, false, true, "OFFER_EXPIRED");
                default -> throw new UnavailableException("RENEWAL_SIMULATOR_STATE_UNAVAILABLE", true);
            };
        } catch (UnavailableException sanitized) {
            throw sanitized;
        } catch (RuntimeException unavailable) {
            throw new UnavailableException("RENEWAL_SIMULATOR_UNAVAILABLE", true);
        }
    }

    @Override
    public void complete(String providerRenewalId, boolean successful) {
        if (!available() || !RenewalProviderSupport.opaque(providerRenewalId, 22)) {
            throw new UnavailableException("RENEWAL_SIMULATION_DISABLED", false);
        }
        try {
            if (!Long.valueOf(1).equals(redis.execute(COMPLETE, List.of(key(providerRenewalId)),
                    successful ? "COMPLETED" : "FAILED", Long.toString(clock.instant().getEpochSecond())))) {
                throw new UnavailableException("RENEWAL_SIMULATION_NOT_PENDING", false);
            }
        } catch (UnavailableException sanitized) {
            throw sanitized;
        } catch (RuntimeException unavailable) {
            throw new UnavailableException("RENEWAL_SIMULATOR_UNAVAILABLE", true);
        }
    }

    private void requireInput(Dispatch dispatch) {
        if (!available()) {
            throw new UnavailableException("RENEWAL_SIMULATION_DISABLED", false);
        }
        RenewalProviderSupport.validate(dispatch, configurationFingerprint());
    }

    private static String input(Dispatch dispatch) {
        return MembershipRenewalProperties.digest(JSON.writeValueAsString(dispatch));
    }

    private static String providerId(Dispatch dispatch) {
        return RenewalProviderSupport.sha256Url("unswsoc-simulated-renewal:" + dispatch.operationId()).substring(0, 22);
    }

    private static String successor(String id) {
        return RenewalProviderSupport.sha256Url("unswsoc-simulated-successor:" + id).substring(0, 22);
    }

    private String key(String id) {
        return namespace + ":{" + id + "}";
    }
}
