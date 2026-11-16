package com.unswsoc.backend.proof;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Includes retained and uncertain allocations in the provider's finite session budget. */
@Component
public class MembershipSessionAdmission {
    public static final int PROVIDER_CAPACITY = 100;
    public static final int REQUEST_SECONDS = 120;
    public static final int RETENTION_SECONDS = 120;
    private static final long SLOT_MILLIS = (REQUEST_SECONDS + RETENTION_SECONDS) * 1_000L;
    private static final long REDIS_RETRY_MILLIS = 2_000L;

    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> RESERVE = new DefaultRedisScript<>("""
            local now = tonumber(ARGV[1])
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now)
            local retry = tonumber(redis.call('HGET', KEYS[2], 'until') or '0')
            if retry > now then return {'BUSY', tostring(retry - now)} end
            if redis.call('ZCARD', KEYS[1]) >= tonumber(ARGV[3]) then
              local first = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES')
              return {'FULL', tostring(tonumber(first[2]) - now)}
            end
            redis.call('ZADD', KEYS[1], now + tonumber(ARGV[4]), ARGV[2])
            redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[4]) + 1000)
            return {'OK', '0'}
            """, List.class);
    private static final DefaultRedisScript<Long> CAPACITY = new DefaultRedisScript<>("""
            redis.call('ZREM', KEYS[1], ARGV[1])
            local delay = math.min(30000, tonumber(redis.call('HGET', KEYS[2], 'delay') or '1000') * 2)
            local untilAt = math.max(tonumber(redis.call('HGET', KEYS[2], 'until') or '0'), tonumber(ARGV[2]) + delay)
            redis.call('HSET', KEYS[2], 'delay', delay, 'until', untilAt)
            redis.call('PEXPIRE', KEYS[2], tonumber(ARGV[3]))
            return untilAt - tonumber(ARGV[2])
            """, Long.class);
    private static final DefaultRedisScript<Long> CONFIRM = new DefaultRedisScript<>("""
            if redis.call('ZSCORE', KEYS[1], ARGV[1]) then
              local deadline = math.max(tonumber(redis.call('ZSCORE', KEYS[1], ARGV[1])), tonumber(ARGV[2]))
              redis.call('ZADD', KEYS[1], deadline, ARGV[1])
            end
            local last = redis.call('ZREVRANGE', KEYS[1], 0, 0, 'WITHSCORES')
            if #last > 0 then redis.call('PEXPIRE', KEYS[1], math.max(1, tonumber(last[2]) - tonumber(ARGV[3]) + 1000)) end
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final List<String> keys;
    private final int capacity;

    public MembershipSessionAdmission(StringRedisTemplate redis, MembershipProofProperties config, Clock clock,
            @Value("${unswsoc.vc.redis-namespace:unswsoc:vc}") String namespace,
            @Value("${unswsoc.membership-proof.max-outstanding:80}") int capacity) {
        if (capacity < 1 || capacity > PROVIDER_CAPACITY) {
            throw new IllegalArgumentException("Membership session capacity must be between 1 and 100");
        }
        this.redis = redis;
        this.clock = clock;
        this.capacity = capacity;
        String scope = namespace + ":membership-provider:{" + providerScope(config.managementUrl()) + "}";
        this.keys = List.of(scope + ":slots", scope + ":backoff");
    }

    public String reserve() {
        String ticket = UUID.randomUUID().toString();
        List<?> result = execute(RESERVE, Long.toString(clock.millis()), ticket,
                Integer.toString(capacity), Long.toString(SLOT_MILLIS));
        if (!"OK".equals(result.getFirst())) {
            throw unavailable("FULL".equals(result.getFirst()) ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.SERVICE_UNAVAILABLE,
                    Long.parseLong((String) result.get(1)));
        }
        return ticket;
    }

    public void confirmed(String ticket, Instant expiresAt) {
        // Completed remote sessions still occupy capacity until the original retention deadline.
        execute(CONFIRM, ticket, Long.toString(expiresAt.plusSeconds(RETENTION_SECONDS).toEpochMilli()),
                Long.toString(clock.millis()));
    }

    public ResponseStatusException providerCapacity(String ticket) {
        long delay = execute(CAPACITY, ticket, Long.toString(clock.millis()), Long.toString(SLOT_MILLIS));
        return unavailable(HttpStatus.TOO_MANY_REQUESTS, delay);
    }

    private <T> T execute(DefaultRedisScript<T> script, Object... arguments) {
        T result;
        try {
            result = redis.execute(script, keys, arguments);
        } catch (DataAccessException failure) {
            // An uncertain write must not fall back to a local admission decision.
            throw unavailable(HttpStatus.SERVICE_UNAVAILABLE, REDIS_RETRY_MILLIS);
        }
        if (result == null) {
            throw unavailable(HttpStatus.SERVICE_UNAVAILABLE, REDIS_RETRY_MILLIS);
        }
        return result;
    }

    private static ResponseStatusException unavailable(HttpStatus status, long delayMillis) {
        long retry = Math.max(1, (delayMillis + 999) / 1000);
        return new ResponseStatusException(status, "Membership verification is busy; retry later") {
            @Override
            public HttpHeaders getHeaders() {
                HttpHeaders headers = new HttpHeaders();
                headers.set(HttpHeaders.RETRY_AFTER, Long.toString(retry));
                return HttpHeaders.readOnlyHttpHeaders(headers);
            }
        };
    }

    private static String providerScope(String url) {
        try {
            String normalized = url == null || url.isBlank() ? "disabled" : URI.create(url).normalize().toString().replaceAll("/+$", "");
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
