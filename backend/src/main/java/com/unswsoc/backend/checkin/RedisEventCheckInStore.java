package com.unswsoc.backend.checkin;

import com.unswsoc.backend.proof.RedisMembershipProofStore;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Event-scoped, single-use proof sessions. Terminal success is published only after database commit. */
@Component
public class RedisEventCheckInStore {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DefaultRedisScript<Long> CURRENT = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'request') ~= ARGV[1]
              or redis.call('HGET', KEYS[1], 'config') ~= ARGV[2]
              or redis.call('HGET', KEYS[1], 'poller') ~= ARGV[3]
              or redis.call('HGET', KEYS[1], 'completed') == 'true'
              or tonumber(ARGV[4]) >= tonumber(redis.call('HGET', KEYS[1], 'expires') or '0')
              or tonumber(ARGV[4]) >= tonumber(redis.call('HGET', KEYS[1], 'lease') or '0') then return 0 end
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> FINISH = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'request') ~= ARGV[1]
              or redis.call('HGET', KEYS[1], 'config') ~= ARGV[2]
              or redis.call('HGET', KEYS[1], 'poller') ~= ARGV[3]
              or tonumber(ARGV[5]) >= tonumber(redis.call('HGET', KEYS[1], 'expires') or '0')
              or tonumber(ARGV[5]) >= tonumber(redis.call('HGET', KEYS[1], 'lease') or '0') then return 0 end
            redis.call('HSET', KEYS[1], 'completed', 'true', 'result', ARGV[4])
            redis.call('HDEL', KEYS[1], 'poller', 'lease', 'remote', 'capability', 'outcome', 'membership')
            return 1
            """, Long.class);
    private static final DefaultRedisScript<String> COMPLETED = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], 'request') ~= ARGV[1]
              or redis.call('HGET', KEYS[1], 'config') ~= ARGV[2]
              or redis.call('HGET', KEYS[1], 'completed') ~= 'true' then return nil end
            return redis.call('HGET', KEYS[1], 'result')
            """, String.class);
    private final StringRedisTemplate redis;
    private final RedisMembershipProofStore sessions;
    private final String namespace;

    public RedisEventCheckInStore(StringRedisTemplate redis,
            @Value("${unswsoc.vc.redis-namespace:unswsoc:vc}") String namespace) {
        this.redis = redis;
        this.namespace = namespace + ":event-check-in";
        this.sessions = new RedisMembershipProofStore(redis, this.namespace);
    }

    public RedisMembershipProofStore.Allocation start(UUID owner, UUID event, String config, Instant now) {
        return sessions.start(owner, event, config, now, true);
    }

    public void publish(UUID owner, UUID event, String fence, String request, URI uri, Instant start,
            Instant expires, String remote, String capability, Instant now) {
        sessions.publish(owner, event, fence, request, uri, start, expires, remote, capability, now);
    }

    public RedisMembershipProofStore.Claim claim(UUID owner, UUID event, String request, String config, Instant now) {
        return sessions.claim(owner, event, request, config, now, true);
    }

    public boolean release(UUID owner, UUID event, String request, String fence, Instant now, boolean completed) {
        return sessions.release(owner, event, request, fence, now, completed);
    }

    public void answer(UUID owner, UUID event, String request, String config, Instant now, String outcome, UUID membership) {
        sessions.answer(owner, event, request, config, now, outcome, membership);
    }

    public boolean isCurrent(UUID owner, UUID event, String request, String config, String fence, Instant now) {
        return Long.valueOf(1).equals(redis.execute(CURRENT, key(owner, event), request, config, fence,
                Long.toString(now.toEpochMilli())));
    }

    public boolean finish(UUID owner, UUID event, String request, String fence, String config, Instant now,
            EventCheckInResult result) {
        return Long.valueOf(1).equals(redis.execute(FINISH, key(owner, event), request, config, fence,
                JSON.writeValueAsString(result), Long.toString(now.toEpochMilli())));
    }

    public Optional<EventCheckInResult> completed(UUID owner, UUID event, String request, String config) {
        String result = redis.execute(COMPLETED, key(owner, event), request, config);
        return result == null ? Optional.empty() : Optional.of(JSON.readValue(result, EventCheckInResult.class));
    }

    private List<String> key(UUID owner, UUID event) {
        return List.of(namespace + ":membership-proof:{" + owner + ":" + event + "}");
    }
}
