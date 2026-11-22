package com.unswsoc.backend.service;

import com.unswsoc.backend.exception.SignInUnavailableException;
import com.unswsoc.backend.vc.PresentationProfile;
import com.unswsoc.backend.vc.PresentationRequest;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Coordinates one browser's allocation across independently loaded sessions and backend instances. */
@Component
public class RedisSignInCoordinator {

	private static final Duration ALLOCATION_LEASE = Duration.ofSeconds(30);
	private static final Duration WAIT_LIMIT = Duration.ofSeconds(5);
	private static final long RETENTION_MILLIS = 60_000;

	@SuppressWarnings("rawtypes")
	private static final DefaultRedisScript<List> CLAIM = new DefaultRedisScript<>("""
			local now = tonumber(ARGV[1])
			if redis.call('HEXISTS', KEYS[1], 'closed') == 1 then return {'CLOSED'} end
			local expires = tonumber(redis.call('HGET', KEYS[1], 'expires') or '0')
			if redis.call('HEXISTS', KEYS[1], 'request') == 1 and now < expires then
			  return {'READY', redis.call('HGET', KEYS[1], 'request'), redis.call('HGET', KEYS[1], 'profile'),
			    redis.call('HGET', KEYS[1], 'uri'), tostring(expires), redis.call('HGET', KEYS[1], 'simulated')}
			end
			local lease = tonumber(redis.call('HGET', KEYS[1], 'lease') or '0')
			if redis.call('HEXISTS', KEYS[1], 'owner') == 1 and now < lease then return {'BUSY'} end
			local nextStart = tonumber(redis.call('HGET', KEYS[1], 'next') or '0')
			if now < nextStart then return {'COOLDOWN', tostring(nextStart)} end
			redis.call('HSET', KEYS[1], 'owner', ARGV[2], 'lease', now + tonumber(ARGV[3]),
			  'next', now + tonumber(ARGV[4]))
			redis.call('HDEL', KEYS[1], 'request', 'profile', 'uri', 'expires', 'simulated')
			redis.call('PEXPIREAT', KEYS[1], now + math.max(tonumber(ARGV[3]), tonumber(ARGV[4])) + tonumber(ARGV[5]))
			return {'CREATE'}
			""", List.class);

	private static final DefaultRedisScript<Long> PUBLISH = new DefaultRedisScript<>("""
			if redis.call('HGET', KEYS[1], 'owner') ~= ARGV[1] then return 0 end
			local now = tonumber(ARGV[2])
			if now >= tonumber(redis.call('HGET', KEYS[1], 'lease')) or now >= tonumber(ARGV[6]) then return 0 end
			redis.call('HSET', KEYS[1], 'request', ARGV[3], 'profile', ARGV[4], 'uri', ARGV[5],
			  'expires', ARGV[6], 'simulated', ARGV[7])
			redis.call('HDEL', KEYS[1], 'owner', 'lease')
			local nextStart = tonumber(redis.call('HGET', KEYS[1], 'next') or '0')
			redis.call('PEXPIREAT', KEYS[1], math.max(tonumber(ARGV[6]), nextStart) + tonumber(ARGV[8]))
			return 1
			""", Long.class);

	private static final DefaultRedisScript<Long> FAILED = new DefaultRedisScript<>("""
			if redis.call('HGET', KEYS[1], 'owner') ~= ARGV[1] then return 0 end
			redis.call('HDEL', KEYS[1], 'owner', 'lease')
			local nextStart = tonumber(redis.call('HGET', KEYS[1], 'next') or '0')
			redis.call('PEXPIREAT', KEYS[1], math.max(tonumber(ARGV[2]), nextStart) + tonumber(ARGV[3]))
			return 1
			""", Long.class);

	private static final DefaultRedisScript<Long> CLEAR = new DefaultRedisScript<>("""
			if redis.call('HGET', KEYS[1], 'request') ~= ARGV[1] then return 0 end
			-- Fence starts using old session wrappers until invalidation or ID rotation finishes.
			redis.call('HSET', KEYS[1], 'closed', 'true')
			redis.call('HDEL', KEYS[1], 'request', 'profile', 'uri', 'expires', 'simulated', 'owner', 'lease')
			redis.call('PEXPIRE', KEYS[1], ARGV[2])
			return 1
			""", Long.class);

	private final StringRedisTemplate redis;
	private final Clock clock;
	private final String namespace;

	public RedisSignInCoordinator(StringRedisTemplate redis, Clock clock,
			@Value("${spring.session.data.redis.namespace:unswsoc:http-session}") String namespace) {
		this.redis = redis;
		this.clock = clock;
		this.namespace = namespace;
	}

	public PresentationRequest start(String sessionId, Duration cooldown, Supplier<PresentationRequest> factory) {
		String key = key(sessionId);
		String owner = UUID.randomUUID().toString();
		long waitUntil = System.nanoTime() + WAIT_LIMIT.toNanos();
		while (true) {
			Instant now = clock.instant();
			List<?> result = redis.execute(CLAIM, List.of(key), Long.toString(now.toEpochMilli()), owner,
					Long.toString(ALLOCATION_LEASE.toMillis()), Long.toString(cooldown.toMillis()),
					Long.toString(RETENTION_MILLIS));
			String state = (String) result.getFirst();
			if ("READY".equals(state)) {
				return new PresentationRequest((String) result.get(1), PresentationProfile.valueOf((String) result.get(2)),
						URI.create((String) result.get(3)), Instant.ofEpochMilli(Long.parseLong((String) result.get(4))),
						Boolean.parseBoolean((String) result.get(5)));
			}
			if ("COOLDOWN".equals(state)) {
				throw new SignInUnavailableException(HttpStatus.TOO_MANY_REQUESTS,
						SignInAdmission.secondsUntil(now, Instant.ofEpochMilli(Long.parseLong((String) result.get(1)))));
			}
			if ("CREATE".equals(state)) {
				return create(key, owner, factory);
			}
			if ("CLOSED".equals(state) || System.nanoTime() >= waitUntil) {
				throw new SignInUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, 1);
			}
			try {
				Thread.sleep(20);
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				throw new SignInUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, 1);
			}
		}
	}

	public boolean isBound(String sessionId, String requestId) {
		return requestId.equals(redis.opsForHash().get(key(sessionId), "request"));
	}

	public boolean clear(String sessionId, String requestId) {
		return Long.valueOf(1).equals(redis.execute(CLEAR, List.of(key(sessionId)), requestId,
				Long.toString(RETENTION_MILLIS)));
	}

	private PresentationRequest create(String key, String owner, Supplier<PresentationRequest> factory) {
		try {
			PresentationRequest request = factory.get();
			Long published = redis.execute(PUBLISH, List.of(key), owner, Long.toString(clock.instant().toEpochMilli()),
					request.requestId(), request.profile().name(), request.walletUri().toString(),
					Long.toString(request.expiresAt().toEpochMilli()), Boolean.toString(request.simulated()),
					Long.toString(RETENTION_MILLIS));
			if (!Long.valueOf(1).equals(published)) {
				// An expired creator must never overwrite a newer browser binding.
				throw new SignInUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, 1);
			}
			return request;
		} catch (RuntimeException failure) {
			redis.execute(FAILED, List.of(key), owner, Long.toString(clock.instant().toEpochMilli()),
					Long.toString(RETENTION_MILLIS));
			throw failure;
		}
	}

	private String key(String sessionId) {
		return namespace + ":signin:{" + sessionId + "}";
	}
}
