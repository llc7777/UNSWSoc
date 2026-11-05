package com.unswsoc.backend.vc;

import com.unswsoc.backend.identity.StudentIdentifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/** Lua transitions keep claims atomic across instances. No raw credential is stored. */
@Component
public class RedisVcRequestStore implements VcRequestStore {

	private static final long TOMBSTONE_MILLIS = 60_000;
	private static final DefaultRedisScript<Long> CREATE = new DefaultRedisScript<>("""
			if redis.call('EXISTS', KEYS[1]) == 1 then return 0 end
			redis.call('HSET', KEYS[1], 'state', 'PENDING', 'profile', ARGV[1],
			  'expires', ARGV[2], 'simulated', ARGV[3], 'started', ARGV[7])
			redis.call('PEXPIREAT', KEYS[1], tonumber(ARGV[2]) + tonumber(ARGV[6]))
			redis.call('HSET', KEYS[2], 'remote', ARGV[4], 'capability', ARGV[5])
			redis.call('PEXPIREAT', KEYS[2], ARGV[2])
			return 1
			""", Long.class);

	@SuppressWarnings("rawtypes")
	private static final DefaultRedisScript<List> CLAIM = new DefaultRedisScript<>("""
			if redis.call('EXISTS', KEYS[1]) == 0 then return {'MISSING'} end
			local now = tonumber(ARGV[1])
			local expires = tonumber(redis.call('HGET', KEYS[1], 'expires'))
			local state = redis.call('HGET', KEYS[1], 'state')
			if state == 'COMPLETED' then return {'MISSING'} end
			if now >= expires then
			  redis.call('DEL', KEYS[2])
			  redis.call('HSET', KEYS[1], 'state', 'EXPIRED')
			  return {'EXPIRED'}
			end
			if state == 'UNCERTAIN' then return {'UNCERTAIN'} end
			if state == 'PROCESSING' then
			  if now < tonumber(redis.call('HGET', KEYS[1], 'lease')) then return {'BUSY'} end
			  redis.call('DEL', KEYS[2])
			  redis.call('HSET', KEYS[1], 'state', 'UNCERTAIN')
			  redis.call('HDEL', KEYS[1], 'owner', 'lease')
			  return {'UNCERTAIN'}
			end
			if redis.call('EXISTS', KEYS[2]) == 0 then return {'EXPIRED'} end
			redis.call('HSET', KEYS[1], 'state', 'PROCESSING', 'owner', ARGV[2],
			  'lease', math.min(now + tonumber(ARGV[3]), expires))
			return {'CLAIMED', redis.call('HGET', KEYS[1], 'profile'), tostring(expires),
			  redis.call('HGET', KEYS[1], 'simulated'), redis.call('HGET', KEYS[2], 'remote') or '',
			  redis.call('HGET', KEYS[2], 'capability') or '',
			  redis.call('HGET', KEYS[2], 'outcome') or '', redis.call('HGET', KEYS[2], 'student') or '',
			  redis.call('HGET', KEYS[1], 'started') or ''}
			""", List.class);

	private static final DefaultRedisScript<Long> TRANSITION = new DefaultRedisScript<>("""
			if redis.call('HGET', KEYS[1], 'state') ~= 'PROCESSING'
			  or redis.call('HGET', KEYS[1], 'owner') ~= ARGV[1] then return 0 end
			local now = tonumber(ARGV[2])
			local expires = tonumber(redis.call('HGET', KEYS[1], 'expires'))
			local lease = tonumber(redis.call('HGET', KEYS[1], 'lease'))
			local target = ARGV[3]
			if now >= expires then target = 'EXPIRED'
			elseif now >= lease then target = 'UNCERTAIN' end
			redis.call('HSET', KEYS[1], 'state', target)
			redis.call('HDEL', KEYS[1], 'owner', 'lease')
			if target ~= 'PENDING' then
			  redis.call('DEL', KEYS[2])
			  redis.call('PEXPIRE', KEYS[1], ARGV[4])
			end
			if target == ARGV[3] then return 1 end
			return 0
			""", Long.class);

	private static final DefaultRedisScript<Long> ANSWER = new DefaultRedisScript<>("""
			if redis.call('EXISTS', KEYS[1]) == 0 then return 0 end
			if tonumber(ARGV[1]) >= tonumber(redis.call('HGET', KEYS[1], 'expires')) then return -1 end
			if redis.call('EXISTS', KEYS[2]) == 0 then return -1 end
			if redis.call('HGET', KEYS[1], 'simulated') ~= 'true' then return 0 end
			local state = redis.call('HGET', KEYS[1], 'state')
			if state ~= 'PENDING' and state ~= 'PROCESSING' then return -1 end
			if state == 'PROCESSING'
			  and tonumber(ARGV[1]) >= tonumber(redis.call('HGET', KEYS[1], 'lease')) then return -1 end
			if redis.call('HEXISTS', KEYS[2], 'outcome') == 1 then return -1 end
			-- An unanswered poll keeps ownership while the first wallet answer is recorded.
			if ARGV[2] == 'VALID' and redis.call('HGET', KEYS[1], 'profile') == 'STUDENT_SIGN_IN'
			  and ARGV[4] ~= 'true' then return -2 end
			local student = ''
			if ARGV[2] == 'VALID' and redis.call('HGET', KEYS[1], 'profile') == 'STUDENT_SIGN_IN' then
			  student = ARGV[3]
			end
			redis.call('HSET', KEYS[2], 'outcome', ARGV[2], 'student', student)
			redis.call('PEXPIREAT', KEYS[2], redis.call('HGET', KEYS[1], 'expires'))
			return 1
			""", Long.class);

	private final StringRedisTemplate redis;
	private final String namespace;

	public RedisVcRequestStore(StringRedisTemplate redis,
			@Value("${unswsoc.vc.redis-namespace:unswsoc:vc}") String namespace) {
		this.redis = redis;
		this.namespace = namespace;
	}

	@Override
	public void create(String requestId, Request request) {
		Long created = redis.execute(CREATE, keys(requestId), request.profile().name(),
				Long.toString(request.expiresAt().toEpochMilli()), Boolean.toString(request.simulated()),
				empty(request.remoteSessionId()), empty(request.capability()), Long.toString(TOMBSTONE_MILLIS),
				Long.toString(request.startedAt().toEpochMilli()));
		if (!Long.valueOf(1).equals(created)) {
			throw new IllegalStateException("Presentation request already exists");
		}
	}

	@Override
	public Claim claim(String requestId, Instant now, Duration lease) {
		String owner = UUID.randomUUID().toString();
		List<?> values = redis.execute(CLAIM, keys(requestId), Long.toString(now.toEpochMilli()), owner,
				Long.toString(lease.toMillis()));
		State state = State.valueOf((String) values.getFirst());
		if (state != State.CLAIMED) {
			return new Claim(state, null, null);
		}
		String outcome = (String) values.get(6);
		String startedAt = (String) values.get(8);
		return new Claim(state, owner, new Request(PresentationProfile.valueOf((String) values.get(1)),
				startedAt.isEmpty() ? null : Instant.ofEpochMilli(Long.parseLong(startedAt)),
				Instant.ofEpochMilli(Long.parseLong((String) values.get(2))), Boolean.parseBoolean((String) values.get(3)),
				blankToNull((String) values.get(4)), blankToNull((String) values.get(5)),
				outcome.isEmpty() ? null : SimulatedOutcome.valueOf(outcome), blankToNull((String) values.get(7))));
	}

	@Override
	public boolean release(String requestId, String owner, Instant now) {
		return transition(requestId, owner, now, "PENDING");
	}

	@Override
	public boolean complete(String requestId, String owner, Instant now) {
		return transition(requestId, owner, now, "COMPLETED");
	}

	@Override
	public void uncertain(String requestId, String owner, Instant now) {
		transition(requestId, owner, now, "UNCERTAIN");
	}

	@Override
	public void answer(String requestId, SimulatedOutcome outcome, String studentId, Instant now) {
		boolean validStudentId = StudentIdentifier.isValid(studentId);
		// Lua checks the immutable profile before writing, without normalizing or encoding an invalid identifier.
		Long result = redis.execute(ANSWER, keys(requestId), Long.toString(now.toEpochMilli()), outcome.name(),
				validStudentId ? studentId : "", Boolean.toString(validStudentId));
		if (Long.valueOf(-2).equals(result)) {
			throw new IllegalArgumentException("A valid sign-in presentation needs a valid student identifier");
		}
		if (Long.valueOf(-1).equals(result)) {
			throw new IllegalStateException("Simulated request was already answered, is busy, or has expired");
		}
		if (!Long.valueOf(1).equals(result)) {
			throw new NoSuchElementException("No pending simulated request with that ID");
		}
	}

	private boolean transition(String requestId, String owner, Instant now, String target) {
		return Long.valueOf(1).equals(redis.execute(TRANSITION, keys(requestId), owner,
				Long.toString(now.toEpochMilli()), target, Long.toString(TOMBSTONE_MILLIS)));
	}

	private List<String> keys(String requestId) {
		// Same hash tag permits atomic scripts on a Redis Cluster too.
		String prefix = namespace + ":{" + requestId + "}:";
		return List.of(prefix + "state", prefix + "payload");
	}

	private static String empty(String value) {
		return value == null ? "" : value;
	}

	private static String blankToNull(String value) {
		return value.isEmpty() ? null : value;
	}
}
