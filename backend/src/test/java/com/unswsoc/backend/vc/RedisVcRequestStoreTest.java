package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.unswsoc.backend.config.SessionUser;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.JdkSerializationRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.session.data.redis.RedisSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;

/** Uses the dedicated test Redis, never FLUSHDB or an application's namespace. */
class RedisVcRequestStoreTest {

	private final String namespace = "unswsoc:test:" + UUID.randomUUID();
	private LettuceConnectionFactory connection;
	private StringRedisTemplate redis;
	private RedisVcRequestStore first;
	private RedisVcRequestStore second;

	@BeforeEach
	void connect() {
		RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(
				System.getenv().getOrDefault("REDIS_HOST", "localhost"),
				Integer.parseInt(System.getenv().getOrDefault("REDIS_PORT", "6379")));
		String password = System.getenv("REDIS_PASSWORD");
		if (password != null && !password.isEmpty()) {
			config.setPassword(RedisPassword.of(password));
		}
		connection = new LettuceConnectionFactory(config);
		connection.afterPropertiesSet();
		connection.start();
		redis = new StringRedisTemplate(connection);
		first = new RedisVcRequestStore(redis, namespace);
		second = new RedisVcRequestStore(redis, namespace);
		assertThat(redis.getConnectionFactory().getConnection().ping()).isEqualTo("PONG");
	}

	@AfterEach
	void cleanOnlyThisTest() {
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

	@Test
	void anotherClientAndARecreatedClientCanFinishTheSameWalletRequest() {
		var initiating = new SimulatedVcPlatformClient(Clock.systemUTC(), first);
		var walletOnSecondInstance = new SimulatedVcPlatformClient(Clock.systemUTC(), second);
		for (String studentId : new String[] {"z1234567", "Z1234567", "opaque_" + "Ab9".repeat(12) + "X", "x".repeat(128)}) {
			String id = initiating.startPresentation(PresentationProfile.STUDENT_SIGN_IN, "Test").requestId();
			walletOnSecondInstance.present(id, SimulatedOutcome.VALID, studentId);
			var afterRestart = new SimulatedVcPlatformClient(Clock.systemUTC(), new RedisVcRequestStore(redis, namespace));
			assertThat(afterRestart.fetchResult(id).claims()).isEqualTo(new VerifiedClaims("unsw", studentId));
			assertThat(initiating.fetchResult(id).reasonCode()).isEqualTo("REQUEST_NOT_FOUND");
			assertThat(redis.hasKey(payloadKey(id))).isFalse();
		}
	}

	@Test
	void originalCreationTimeSurvivesRedisRoundTripAndStoreReplacement() {
		Instant startedAt = Instant.now().minusSeconds(5).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
		String id = UUID.randomUUID().toString();
		first.create(id, new VcRequestStore.Request(PresentationProfile.STUDENT_SIGN_IN,
				startedAt, startedAt.plusSeconds(120), false, "remote-secret", "capability-secret", null, null));
		var restarted = new RedisVcRequestStore(redis, namespace);

		var claim = restarted.claim(id, Instant.now(), Duration.ofSeconds(30));

		assertThat(claim.state()).isEqualTo(VcRequestStore.State.CLAIMED);
		assertThat(claim.request().startedAt()).isEqualTo(startedAt);
		assertThat(redis.opsForHash().get(stateKey(id), "started")).isEqualTo(Long.toString(startedAt.toEpochMilli()));
		assertThat(restarted.release(id, claim.owner(), Instant.now())).isTrue();
		assertThat(second.claim(id, Instant.now(), Duration.ofSeconds(30)).request().startedAt()).isEqualTo(startedAt);
	}

	@Test
	void legacyRedisRequestDoesNotInventACreationTime() {
		String id = createRemote();
		redis.opsForHash().delete(stateKey(id), "started");
		var restarted = new RedisVcRequestStore(redis, namespace);

		var claim = restarted.claim(id, Instant.now(), Duration.ofSeconds(30));

		assertThat(claim.state()).isEqualTo(VcRequestStore.State.CLAIMED);
		assertThat(claim.request().startedAt()).isNull();
	}

	@Test
	void simultaneousWorkersHaveExactlyOneOwner() throws Exception {
		String id = createRemote();
		CountDownLatch start = new CountDownLatch(1);
		List<Future<VcRequestStore.Claim>> results = new ArrayList<>();
		try (var workers = Executors.newFixedThreadPool(12)) {
			for (int i = 0; i < 12; i++) {
				results.add(workers.submit(() -> {
					start.await();
					return second.claim(id, Instant.now(), Duration.ofSeconds(30));
				}));
			}
			start.countDown();
			List<VcRequestStore.Claim> claims = new ArrayList<>();
			for (Future<VcRequestStore.Claim> result : results) {
				claims.add(result.get(10, TimeUnit.SECONDS));
			}
			assertThat(claims.stream().filter(c -> c.state() == VcRequestStore.State.CLAIMED)).hasSize(1);
			assertThat(claims.stream().filter(c -> c.state() == VcRequestStore.State.BUSY)).hasSize(11);
			var winner = claims.stream().filter(c -> c.state() == VcRequestStore.State.CLAIMED).findFirst().orElseThrow();
			assertThat(first.complete(id, winner.owner(), Instant.now())).isTrue();
			assertThat(second.complete(id, winner.owner(), Instant.now())).isFalse();
		}
	}

	@Test
	void crashedWorkerIsFencedAndItsProviderCallIsNeverRetried() {
		String id = createRemote();
		Instant now = Instant.now();
		var lost = first.claim(id, now, Duration.ofSeconds(1));

		assertThat(second.claim(id, now.plusSeconds(2), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.UNCERTAIN);
		assertThat(first.complete(id, lost.owner(), now.plusSeconds(2))).isFalse();
		assertThat(second.claim(id, now.plusSeconds(3), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.UNCERTAIN);
		assertThat(redis.hasKey(payloadKey(id))).isFalse();
	}

	@Test
	void pendingResponseAllowsAnotherInstanceToPollButAmbiguousFailureDoesNot() {
		String id = createRemote();
		Instant now = Instant.now();
		var claim = first.claim(id, now, Duration.ofSeconds(30));
		assertThat(first.release(id, claim.owner(), now)).isTrue();
		var retry = second.claim(id, now, Duration.ofSeconds(30));
		assertThat(retry.state()).isEqualTo(VcRequestStore.State.CLAIMED);
		second.uncertain(id, retry.owner(), now);
		assertThat(first.claim(id, now, Duration.ofSeconds(30)).state()).isEqualTo(VcRequestStore.State.UNCERTAIN);
		assertThat(redis.hasKey(payloadKey(id))).isFalse();
	}

	@Test
	void actualExpiryIsCheckedEvenBeforeRedisEvictsTheTombstone() {
		String id = createRemote();
		assertThat(first.claim(id, Instant.now().plusSeconds(121), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.EXPIRED);
		assertThat(redis.hasKey(payloadKey(id))).isFalse();
		assertThat(redis.getExpire(stateKey(id), TimeUnit.SECONDS)).isBetween(1L, 180L);
	}

	@Test
	void redisExpiresSensitivePayloadWithoutAnyPolling() throws Exception {
		String id = UUID.randomUUID().toString();
		Instant now = Instant.now();
		first.create(id, new VcRequestStore.Request(PresentationProfile.STUDENT_SIGN_IN,
				now, now.plusMillis(150), false, "remote-secret", "capability-secret", null, null));
		Thread.sleep(200);
		assertThat(redis.hasKey(payloadKey(id))).isFalse();
		assertThat(second.claim(id, Instant.now(), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.EXPIRED);
	}

	@Test
	void anAnsweredWalletCannotBypassExpiryOrBeAnsweredTwice() {
		var client = new SimulatedVcPlatformClient(Clock.systemUTC(), first);
		var request = client.startPresentation(PresentationProfile.STUDENT_SIGN_IN, "Test");
		client.present(request.requestId(), SimulatedOutcome.VALID, "z1234567");
		assertThatThrownBy(() -> client.present(request.requestId(), SimulatedOutcome.REVOKED, null))
				.isInstanceOf(IllegalStateException.class);
		assertThat(second.claim(request.requestId(), request.expiresAt(), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.EXPIRED);
	}

	@Test
	void walletCanAnswerDuringAnUnansweredPollWithoutChangingItsOwner() {
		Instant now = Instant.now();
		String id = createSimulated(now.plusSeconds(120));
		var poll = first.claim(id, now, Duration.ofSeconds(30));
		assertThat(poll.request().outcome()).isNull();
		Object lease = redis.opsForHash().get(stateKey(id), "lease");

		for (String invalid : new String[] {" leading", "trailing ", "x".repeat(129), "id\u0000x", "\ud800"}) {
			assertThatThrownBy(() -> second.answer(id, SimulatedOutcome.VALID, invalid, now.plusSeconds(1)))
					.isInstanceOf(IllegalArgumentException.class);
			assertThat(redis.opsForHash().hasKey(payloadKey(id), "outcome")).isFalse();
		}
		second.answer(id, SimulatedOutcome.VALID, "z1234567", now.plusSeconds(1));

		assertThat(redis.opsForHash().get(stateKey(id), "state")).isEqualTo("PROCESSING");
		assertThat(redis.opsForHash().get(stateKey(id), "owner")).isEqualTo(poll.owner());
		assertThat(redis.opsForHash().get(stateKey(id), "lease")).isEqualTo(lease);
		assertThatThrownBy(() -> first.answer(id, SimulatedOutcome.REVOKED, null, now.plusSeconds(1)))
				.isInstanceOf(IllegalStateException.class);
		assertThat(second.release(id, "another-worker", now.plusSeconds(1))).isFalse();
		assertThat(first.release(id, poll.owner(), now.plusSeconds(2))).isTrue();
		assertThat(first.complete(id, poll.owner(), now.plusSeconds(2))).isFalse();

		var nextPoll = new SimulatedVcPlatformClient(Clock.fixed(now.plusSeconds(2), ZoneOffset.UTC), second);
		assertThat(nextPoll.fetchResult(id).claims()).isEqualTo(new VerifiedClaims("unsw", "z1234567"));
		assertThat(nextPoll.fetchResult(id).reasonCode()).isEqualTo("REQUEST_NOT_FOUND");
		assertThat(redis.hasKey(payloadKey(id))).isFalse();
	}

	@Test
	void walletCannotAnswerAtTheProcessingLeaseDeadline() {
		Instant now = Instant.now();
		String id = createSimulated(now.plusSeconds(120));
		var poll = first.claim(id, now, Duration.ofSeconds(30));

		assertThatThrownBy(() -> second.answer(id, SimulatedOutcome.VALID, "z1234567", now.plusSeconds(30)))
				.isInstanceOf(IllegalStateException.class);
		assertThat(redis.opsForHash().hasKey(payloadKey(id), "outcome")).isFalse();
		assertThat(first.complete(id, poll.owner(), now.plusSeconds(30))).isFalse();
		assertThat(second.claim(id, now.plusSeconds(30), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.UNCERTAIN);
		assertThat(redis.hasKey(payloadKey(id))).isFalse();
	}

	@Test
	void walletCannotAnswerAtRequestExpiryDuringAPoll() {
		Instant now = Instant.now();
		String id = createSimulated(now.plusSeconds(120));
		first.claim(id, now.plusSeconds(119), Duration.ofSeconds(30));

		assertThatThrownBy(() -> second.answer(id, SimulatedOutcome.VALID, "z1234567", now.plusSeconds(120)))
				.isInstanceOf(IllegalStateException.class);
		assertThat(redis.opsForHash().hasKey(payloadKey(id), "outcome")).isFalse();
		assertThat(second.claim(id, now.plusSeconds(120), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.EXPIRED);
		assertThat(redis.hasKey(payloadKey(id))).isFalse();
	}

	@Test
	void answeringDuringAPollNeverRecreatesAMissingPayload() {
		Instant now = Instant.now();
		String id = createSimulated(now.plusSeconds(120));
		first.claim(id, now, Duration.ofSeconds(30));
		redis.delete(payloadKey(id));

		assertThatThrownBy(() -> second.answer(id, SimulatedOutcome.VALID, "z1234567", now.plusSeconds(1)))
				.isInstanceOf(IllegalStateException.class);
		assertThat(redis.hasKey(payloadKey(id))).isFalse();
	}

	@Test
	void secretsAreRedactedAndRemovedAfterCompletion() {
		String id = createRemote();
		var claim = first.claim(id, Instant.now(), Duration.ofSeconds(30));
		assertThat(claim.toString()).doesNotContain("remote-secret", "capability-secret");
		assertThat(claim.request().toString()).doesNotContain("remote-secret", "capability-secret");
		assertThat(first.complete(id, claim.owner(), Instant.now())).isTrue();
		assertThat(redis.hasKey(payloadKey(id))).isFalse();
		assertThat(redis.opsForHash().entries(stateKey(id)).values())
				.doesNotContain("remote-secret", "capability-secret");
	}

	@Test
	void browserBindingAndAuthenticatedContextSurviveRepositoryReplacementAndLogout() {
		SessionRepository<Session> original = sessionRepository();
		var session = original.createSession();
		Instant nextStart = Instant.now().plusSeconds(5);
		var presentation = new PresentationRequest("request-bound-to-browser", PresentationProfile.STUDENT_SIGN_IN,
				URI.create("openid4vp://authorize?request_uri=test"), nextStart.plusSeconds(115), false);
		session.setAttribute("pendingRequest", "request-bound-to-browser");
		session.setAttribute("pendingPresentation", presentation);
		session.setAttribute("nextStart", nextStart);
		original.save(session);

		SessionRepository<Session> restarted = sessionRepository();
		var restored = restarted.findById(session.getId());
		assertThat((String) restored.getAttribute("pendingRequest")).isEqualTo("request-bound-to-browser");
		assertThat((PresentationRequest) restored.getAttribute("pendingPresentation")).isEqualTo(presentation);
		assertThat((Instant) restored.getAttribute("nextStart")).isEqualTo(nextStart);
		String oldId = restored.getId();
		restored.changeSessionId();
		var authentication = UsernamePasswordAuthenticationToken.authenticated(new SessionUser(UUID.randomUUID()),
				null, List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
		restored.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(authentication));
		restored.removeAttribute("pendingRequest");
		restored.removeAttribute("pendingPresentation");
		restored.removeAttribute("nextStart");
		restarted.save(restored);

		assertThat(original.findById(oldId)).isNull();
		var signedIn = original.findById(restored.getId());
		SecurityContextImpl context = signedIn.getAttribute("SPRING_SECURITY_CONTEXT");
		assertThat(context.getAuthentication().getPrincipal()).isEqualTo(authentication.getPrincipal());
		assertThat((Object) signedIn.getAttribute("pendingRequest")).isNull();
		assertThat((Object) signedIn.getAttribute("pendingPresentation")).isNull();
		assertThat((Object) signedIn.getAttribute("nextStart")).isNull();
		original.deleteById(signedIn.getId());
		assertThat(restarted.findById(signedIn.getId())).isNull();
	}

	@SuppressWarnings("unchecked")
	private SessionRepository<Session> sessionRepository() {
		RedisTemplate<String, Object> template = new RedisTemplate<>();
		template.setConnectionFactory(connection);
		template.setKeySerializer(new StringRedisSerializer());
		template.setHashKeySerializer(new StringRedisSerializer());
		template.setValueSerializer(new JdkSerializationRedisSerializer());
		template.setHashValueSerializer(new JdkSerializationRedisSerializer());
		template.afterPropertiesSet();
		RedisSessionRepository repository = new RedisSessionRepository(template);
		repository.setRedisKeyNamespace(namespace + ":http");
		return (SessionRepository<Session>) (SessionRepository<?>) repository;
	}

	private String createRemote() {
		String id = UUID.randomUUID().toString();
		Instant now = Instant.now();
		first.create(id, new VcRequestStore.Request(PresentationProfile.STUDENT_SIGN_IN,
				now, now.plusSeconds(120), false, "remote-secret", "capability-secret", null, null));
		return id;
	}

	private String createSimulated(Instant expiresAt) {
		String id = UUID.randomUUID().toString();
		first.create(id, new VcRequestStore.Request(PresentationProfile.STUDENT_SIGN_IN,
				expiresAt.minusSeconds(120), expiresAt, true, null, null, null, null));
		return id;
	}

	private String payloadKey(String id) {
		return namespace + ":{" + id + "}:payload";
	}

	private String stateKey(String id) {
		return namespace + ":{" + id + "}:state";
	}
}
