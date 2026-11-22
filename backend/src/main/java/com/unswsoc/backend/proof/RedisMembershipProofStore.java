package com.unswsoc.backend.proof;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** One bounded allocation per requester and society; Redis leases fence every publication. */
@Component
public class RedisMembershipProofStore {
    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> START = new DefaultRedisScript<>("""
            local now = tonumber(ARGV[1])
            if redis.call('HGET', KEYS[1], 'config') == ARGV[2]
              and redis.call('HGET', KEYS[1], 'completed') ~= 'true'
              and now < tonumber(redis.call('HGET', KEYS[1], 'expires') or '0') then
              return {'READY', redis.call('HGET', KEYS[1], 'request'), redis.call('HGET', KEYS[1], 'uri'),
                redis.call('HGET', KEYS[1], 'expires')}
            end
            if now < tonumber(redis.call('HGET', KEYS[1], 'allocation') or '0') then return {'BUSY'} end
            if not (ARGV[4] == 'true' and redis.call('HGET', KEYS[1], 'completed') == 'true')
              and now < tonumber(redis.call('HGET', KEYS[1], 'next') or '0') then return {'COOLDOWN'} end
            redis.call('DEL', KEYS[1])
            redis.call('HSET', KEYS[1], 'allocator', ARGV[3], 'allocation', now + 15000,
              'next', now + 10000, 'config', ARGV[2])
            redis.call('PEXPIRE', KEYS[1], 75000)
            return {'CREATE'}
            """, List.class);
    private static final DefaultRedisScript<Long> PUBLISH = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'allocator') ~= ARGV[1]
              or tonumber(ARGV[2]) >= tonumber(redis.call('HGET', KEYS[1], 'allocation') or '0')
              or tonumber(ARGV[2]) >= tonumber(ARGV[5]) then return 0 end
            redis.call('HSET', KEYS[1], 'request', ARGV[3], 'uri', ARGV[4], 'expires', ARGV[5],
              'started', ARGV[6], 'remote', ARGV[7], 'capability', ARGV[8])
            redis.call('HDEL', KEYS[1], 'allocator', 'allocation')
            redis.call('PEXPIREAT', KEYS[1], tonumber(ARGV[5]) + 60000)
            return 1
            """, Long.class);
    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> CLAIM = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'request') ~= ARGV[1] then return {'MISSING'} end
            if redis.call('HGET', KEYS[1], 'config') ~= ARGV[2] then return {'MODE_CHANGED'} end
            if ARGV[5] == 'true' and redis.call('HGET', KEYS[1], 'completed') == 'true' then
              return {'COMPLETED'} end
            if tonumber(ARGV[3]) >= tonumber(redis.call('HGET', KEYS[1], 'expires')) then
              redis.call('HDEL', KEYS[1], 'remote', 'capability', 'outcome', 'membership')
              return {'EXPIRED'}
            end
            if tonumber(ARGV[3]) < tonumber(redis.call('HGET', KEYS[1], 'lease') or '0') then return {'BUSY'} end
            redis.call('HSET', KEYS[1], 'poller', ARGV[4], 'lease', tonumber(ARGV[3]) + 15000)
            return {'CLAIMED', redis.call('HGET', KEYS[1], 'started'), redis.call('HGET', KEYS[1], 'expires'),
              redis.call('HGET', KEYS[1], 'remote') or '', redis.call('HGET', KEYS[1], 'capability') or '',
              redis.call('HGET', KEYS[1], 'outcome') or '', redis.call('HGET', KEYS[1], 'membership') or ''}
            """, List.class);
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'request') ~= ARGV[1]
              or redis.call('HGET', KEYS[1], 'poller') ~= ARGV[2] then return 0 end
            local valid = tonumber(ARGV[3]) < tonumber(redis.call('HGET', KEYS[1], 'lease'))
              and tonumber(ARGV[3]) < tonumber(redis.call('HGET', KEYS[1], 'expires'))
            redis.call('HDEL', KEYS[1], 'poller', 'lease')
            if valid then
              if ARGV[4] == 'true' then redis.call('HSET', KEYS[1], 'completed', 'true') end
              return 1
            else return 0 end
            """, Long.class);
    private static final DefaultRedisScript<Long> ANSWER = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'request') ~= ARGV[1]
              or redis.call('HGET', KEYS[1], 'config') ~= ARGV[2] then return 0 end
            if tonumber(ARGV[3]) >= tonumber(redis.call('HGET', KEYS[1], 'expires'))
              or redis.call('HEXISTS', KEYS[1], 'outcome') == 1
              or redis.call('HGET', KEYS[1], 'completed') == 'true' then return -1 end
            redis.call('HSET', KEYS[1], 'outcome', ARGV[4], 'membership', ARGV[5])
            return 1
            """, Long.class);
    private final StringRedisTemplate redis;
    private final String namespace;

    public RedisMembershipProofStore(StringRedisTemplate redis,
            @Value("${unswsoc.vc.redis-namespace:unswsoc:vc}") String namespace) {
        this.redis = redis;
        this.namespace = namespace;
    }

    public Allocation start(UUID owner, UUID society, String config, Instant now) {
        return start(owner, society, config, now, false);
    }

    /** Door sessions may immediately allocate the next attendee after a completed check. */
    public Allocation start(UUID owner, UUID society, String config, Instant now, boolean restartCompleted) {
        String fence = UUID.randomUUID().toString();
        List<?> values = redis.execute(START, keys(owner, society), millis(now), config, fence,
                Boolean.toString(restartCompleted));
        String state = (String) values.getFirst();
        if ("READY".equals(state)) {
            return new Allocation(null, new MembershipProofRequest((String) values.get(1),
                    URI.create((String) values.get(2)), MembershipProofRequest.CLAIMS,
                    instant(values.get(3)), false));
        }
        if (!"CREATE".equals(state)) {
            throw new ResponseStatusException("COOLDOWN".equals(state)
                    ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.SERVICE_UNAVAILABLE, "Proof allocation is busy; retry shortly");
        }
        return new Allocation(fence, null);
    }

    public void publish(UUID owner, UUID society, String fence, String id, URI uri, Instant start,
            Instant expires, String remote, String capability, Instant now) {
        if (!Long.valueOf(1).equals(redis.execute(PUBLISH, keys(owner, society), fence, millis(now), id,
                uri.toString(), millis(expires), millis(start), remote, capability))) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Proof allocation expired; retry");
        }
    }

    public Claim claim(UUID owner, UUID society, String request, String config, Instant now) {
        return claim(owner, society, request, config, now, false);
    }

    public Claim claim(UUID owner, UUID society, String request, String config, Instant now, boolean singleUse) {
        String fence = UUID.randomUUID().toString();
        List<?> values = redis.execute(CLAIM, keys(owner, society), request, config, millis(now), fence,
                Boolean.toString(singleUse));
        String state = (String) values.getFirst();
        if ("MISSING".equals(state)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Membership proof request not found");
        }
        if (!"CLAIMED".equals(state)) {
            return new Claim(state, null, null, null, null, null, null, null);
        }
        return new Claim(state, fence, instant(values.get(1)), instant(values.get(2)),
                (String) values.get(3), (String) values.get(4), (String) values.get(5), (String) values.get(6));
    }

    public boolean release(UUID owner, UUID society, String request, String fence, Instant now, boolean completed) {
        return Long.valueOf(1).equals(redis.execute(RELEASE, keys(owner, society), request, fence, millis(now),
                Boolean.toString(completed)));
    }

    public void answer(UUID owner, UUID society, String request, String config, Instant now,
            String outcome, UUID membership) {
        Long answer = redis.execute(ANSWER, keys(owner, society), request, config, millis(now), outcome,
                membership.toString());
        if (!Long.valueOf(1).equals(answer)) {
            throw new ResponseStatusException(Long.valueOf(-1).equals(answer)
                    ? HttpStatus.CONFLICT : HttpStatus.NOT_FOUND, "No unanswered simulated proof request");
        }
    }

    private List<String> keys(UUID owner, UUID society) {
        return List.of(namespace + ":membership-proof:{" + owner + ":" + society + "}");
    }

    private static String millis(Instant now) {
        return Long.toString(now.toEpochMilli());
    }

    private static Instant instant(Object value) {
        return Instant.ofEpochMilli(Long.parseLong((String) value));
    }

    public record Allocation(String fence, MembershipProofRequest existing) { }

    public record Claim(String state, String fence, Instant startedAt, Instant expiresAt,
            String remote, String capability, String outcome, String membership) {
        @Override
        public String toString() {
            return "MembershipProofClaim[state=" + state + "]";
        }
    }
}
