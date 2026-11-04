package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.exception.SignInRefusedException;
import com.unswsoc.backend.exception.SignInUnavailableException;
import com.unswsoc.backend.vc.PresentationProfile;
import com.unswsoc.backend.vc.PresentationRequest;
import com.unswsoc.backend.vc.PresentationResult;
import com.unswsoc.backend.vc.PresentationStatus;
import com.unswsoc.backend.vc.RedisVcRequestStore;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import com.unswsoc.backend.vc.VcPlatformException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.session.FlushMode;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.data.redis.RedisSessionRepository;
import org.springframework.session.web.http.CookieHttpSessionIdResolver;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.session.web.http.SessionRepositoryFilter;

/** Exercises independent servlet session wrappers and backend instances against isolated Redis keys. */
class RedisSignInCoordinatorTest {

	private final String namespace = "unswsoc:test:" + UUID.randomUUID();
	private final Clock clock = mock(Clock.class);
	private final UserService users = mock(UserService.class);
	private final CredentialCheckLog checkLog = mock(CredentialCheckLog.class);
	private final SecurityContextRepository contexts = mock(SecurityContextRepository.class);
	private final SessionAuthenticationStrategy csrf = mock(SessionAuthenticationStrategy.class);
	private LettuceConnectionFactory connection;
	private StringRedisTemplate redis;
	private Instant now;
	private RedisSignInCoordinator firstCoordinator;
	private RedisSignInCoordinator secondCoordinator;
	private SimulatedVcPlatformClient firstClient;
	private SimulatedVcPlatformClient secondClient;
	private AuthService first;
	private AuthService second;
	private SessionRepository<Session> firstSessions;
	private SessionRepository<Session> secondSessions;
	private SessionRepositoryFilter<Session> firstFilter;
	private SessionRepositoryFilter<Session> secondFilter;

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
		now = Instant.now();
		when(clock.instant()).thenReturn(now);
		firstCoordinator = new RedisSignInCoordinator(redis, clock, namespace + ":signin");
		secondCoordinator = new RedisSignInCoordinator(redis, clock, namespace + ":signin");
		firstClient = spy(new SimulatedVcPlatformClient(clock, new RedisVcRequestStore(redis, namespace + ":vc")));
		secondClient = spy(new SimulatedVcPlatformClient(clock, new RedisVcRequestStore(redis, namespace + ":vc")));
		first = new AuthService(firstClient, users, checkLog, contexts, csrf, admission(), firstCoordinator);
		second = new AuthService(secondClient, users, checkLog, contexts, csrf, admission(), secondCoordinator);
		firstSessions = sessionRepository();
		secondSessions = sessionRepository();
		firstFilter = filter(firstSessions);
		secondFilter = filter(secondSessions);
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
	void overlappingStartsFromIndependentlyLoadedSessionsAcrossInstancesShareOnePresentation() throws Exception {
		String browser = browser();
		CountDownLatch loaded = new CountDownLatch(16);
		CountDownLatch begin = new CountDownLatch(1);
		CountDownLatch allocating = new CountDownLatch(1);
		CountDownLatch finishAllocation = new CountDownLatch(1);
		AtomicInteger allocations = new AtomicInteger();
		Set<HttpSession> wrappers = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
		for (var client : new SimulatedVcPlatformClient[] {firstClient, secondClient}) {
			doAnswer(invocation -> {
				allocations.incrementAndGet();
				allocating.countDown();
				await(finishAllocation);
				return invocation.callRealMethod();
			}).when(client).startPresentation(any(), any());
		}
		var results = new ArrayList<Future<PresentationRequest>>();
		try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
			for (int i = 0; i < 16; i++) {
				int instance = i % 2;
				results.add(workers.submit(() -> {
					AtomicReference<PresentationRequest> result = new AtomicReference<>();
					request(instance, browser, (req, res) -> {
						wrappers.add(req.getSession(false));
						loaded.countDown();
						await(begin);
						result.set(service(instance).startSignIn(req));
					});
					return result.get();
				}));
			}
			try {
				assertThat(loaded.await(5, TimeUnit.SECONDS)).isTrue();
				assertThat(wrappers).hasSize(16);
				begin.countDown();
				assertThat(allocating.await(5, TimeUnit.SECONDS)).isTrue();
			} finally {
				begin.countDown();
				finishAllocation.countDown();
			}
			String id = results.getFirst().get(10, TimeUnit.SECONDS).requestId();
			for (var result : results) {
				assertThat(result.get(10, TimeUnit.SECONDS).requestId()).isEqualTo(id);
			}
			assertThat(allocations).hasValue(1);
			for (int i = 0; i < 16; i++) {
				int instance = i % 2;
				request(instance, browser, (req, res) ->
						assertThat(service(instance).completeSignIn(id, req, res)).isEmpty());
			}
			request(1, browser(), (req, res) -> assertThatThrownBy(() -> second.completeSignIn(id, req, res))
					.isInstanceOf(SignInRefusedException.class));
		}
		verifyNoInteractions(users, contexts, csrf);
	}

	@Test
	void failedAllocationKeepsItsCooldownAcrossBackendInstances() throws Exception {
		String browser = browser();
		doThrow(new VcPlatformException("unavailable"))
				.when(firstClient).startPresentation(any(), any());

		assertThatThrownBy(() -> start(0, browser)).isInstanceOfSatisfying(SignInUnavailableException.class,
				e -> assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
		assertThatThrownBy(() -> start(1, browser)).isInstanceOfSatisfying(SignInUnavailableException.class, e -> {
			assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(e.retryAfterSeconds()).isEqualTo(5);
		});
		verifyNoInteractions(secondClient);

		when(clock.instant()).thenReturn(now.plusSeconds(6));
		PresentationRequest recovered = start(1, browser);
		assertThat(start(0, browser).requestId()).isEqualTo(recovered.requestId());
		verify(firstClient).startPresentation(PresentationProfile.STUDENT_SIGN_IN, AuthService.SIGN_IN_PURPOSE);
		verify(secondClient).startPresentation(PresentationProfile.STUDENT_SIGN_IN, AuthService.SIGN_IN_PURPOSE);
	}

	@Test
	void anExpiredPresentationCanBeReplacedAndOldCleanupCannotRemoveItsReplacement() throws Exception {
		String browser = browser();
		PresentationRequest original = start(0, browser);
		assertThat(start(1, browser).requestId()).isEqualTo(original.requestId());
		when(clock.instant()).thenReturn(original.expiresAt());

		PresentationRequest replacement = start(1, browser);

		assertThat(replacement.requestId()).isNotEqualTo(original.requestId());
		assertThat(firstCoordinator.isBound(browser, original.requestId())).isFalse();
		assertThat(firstCoordinator.isBound(browser, replacement.requestId())).isTrue();
		firstCoordinator.clear(browser, original.requestId());
		assertThat(secondCoordinator.isBound(browser, replacement.requestId())).isTrue();
		assertThat(start(0, browser).requestId()).isEqualTo(replacement.requestId());
	}

	@Test
	void staleServletSessionAttributesCannotOverrideTheSharedBrowserBinding() throws Exception {
		String browser = browser();
		PresentationRequest presentation = start(0, browser);
		request(1, browser, (req, res) -> {
			req.getSession().setAttribute(AuthService.PENDING_REQUEST, "stale-wrapper-value");
			assertThat(second.completeSignIn(presentation.requestId(), req, res)).isEmpty();
		});
		verifyNoInteractions(users, contexts, csrf);
	}

	@Test
	void aCreatorWhoseLeaseExpiredCannotPublishOverAnotherInstancesPresentation() throws Exception {
		String browser = browser();
		CountDownLatch allocating = new CountDownLatch(1);
		CountDownLatch finishAllocation = new CountDownLatch(1);
		AtomicReference<PresentationRequest> stale = new AtomicReference<>();
		doAnswer(invocation -> {
			allocating.countDown();
			await(finishAllocation);
			PresentationRequest result = (PresentationRequest) invocation.callRealMethod();
			stale.set(result);
			return result;
		}).when(firstClient).startPresentation(any(), any());

		try (var workers = Executors.newSingleThreadExecutor()) {
			var abandoned = workers.submit(() -> start(0, browser));
			PresentationRequest replacement;
			try {
				assertThat(allocating.await(5, TimeUnit.SECONDS)).isTrue();
				when(clock.instant()).thenReturn(now.plusSeconds(31));
				replacement = start(1, browser);
			} finally {
				finishAllocation.countDown();
			}
			assertThatThrownBy(() -> abandoned.get(5, TimeUnit.SECONDS))
					.hasCauseInstanceOf(SignInUnavailableException.class);
			assertThat(firstCoordinator.isBound(browser, stale.get().requestId())).isFalse();
			assertThat(firstCoordinator.isBound(browser, replacement.requestId())).isTrue();
			assertThat(start(1, browser).requestId()).isEqualTo(replacement.requestId());
		}
	}

	@Test
	void anOldPollRefusalCannotInvalidateTheBrowsersNewPresentation() throws Exception {
		String browser = browser();
		PresentationRequest original = start(0, browser);
		CountDownLatch polling = new CountDownLatch(1);
		CountDownLatch finishPoll = new CountDownLatch(1);
		doAnswer(invocation -> {
			polling.countDown();
			await(finishPoll);
			return PresentationResult.refused(PresentationStatus.EXPIRED, "REQUEST_EXPIRED", true);
		}).when(firstClient).fetchResult(original.requestId());

		try (var workers = Executors.newSingleThreadExecutor()) {
			var oldPoll = workers.submit(() -> {
				request(0, browser, (req, res) -> first.completeSignIn(original.requestId(), req, res));
				return null;
			});
			PresentationRequest replacement;
			try {
				assertThat(polling.await(5, TimeUnit.SECONDS)).isTrue();
				when(clock.instant()).thenReturn(original.expiresAt());
				replacement = start(1, browser);
			} finally {
				finishPoll.countDown();
			}
			assertThatThrownBy(() -> oldPoll.get(5, TimeUnit.SECONDS))
					.hasCauseInstanceOf(SignInRefusedException.class);
			assertThat(firstSessions.findById(browser)).isNotNull();
			assertThat(firstCoordinator.isBound(browser, replacement.requestId())).isTrue();
			request(1, browser, (req, res) ->
					assertThat(second.completeSignIn(replacement.requestId(), req, res)).isEmpty());
		}
	}

	@Test
	void overlappingTerminalPollsOnTwoInstancesLogTheRefusalOnce() throws Exception {
		String browser = browser();
		PresentationRequest request = start(0, browser);
		// Both polls fetch the final refused result before either one consumes the request.
		CountDownLatch bothFetched = new CountDownLatch(2);
		org.mockito.stubbing.Answer<PresentationResult> refused = invocation -> {
			bothFetched.countDown();
			await(bothFetched);
			return PresentationResult.refused(PresentationStatus.EXPIRED, "FRESHNESS_CHECK_FAILED", true);
		};
		doAnswer(refused).when(firstClient).fetchResult(request.requestId());
		doAnswer(refused).when(secondClient).fetchResult(request.requestId());

		try (var workers = Executors.newFixedThreadPool(2)) {
			var one = workers.submit(() -> {
				request(0, browser, (req, res) -> first.completeSignIn(request.requestId(), req, res));
				return null;
			});
			var other = workers.submit(() -> {
				request(1, browser, (req, res) -> second.completeSignIn(request.requestId(), req, res));
				return null;
			});
			// Each poll ends refused. The one that loses may instead hit the session filter's commit failing, because
			// the winner already deleted the shared session; that is session handling, not what this test is about.
			for (var poll : java.util.List.of(one, other)) {
				assertThatThrownBy(() -> poll.get(10, TimeUnit.SECONDS)).satisfies(failure ->
						assertThat(failure.getCause()).isInstanceOfAny(
								SignInRefusedException.class, IllegalStateException.class));
			}
		}

		verify(checkLog, times(1)).record(eq(CredentialCheckAction.SIGN_IN), eq(CredentialCheckResult.REFUSED),
				eq("FRESHNESS_CHECK_FAILED"), isNull(), isNull(), isNull());
	}

	@Test
	void terminalCleanupFencesNewStartsUntilTheBrowserSessionIsReplaced() throws Exception {
		String browser = browser();
		PresentationRequest original = start(0, browser);

		assertThat(firstCoordinator.clear(browser, original.requestId())).isTrue();
		assertThat(secondCoordinator.isBound(browser, original.requestId())).isFalse();
		assertThatThrownBy(() -> start(1, browser)).isInstanceOfSatisfying(SignInUnavailableException.class,
				e -> assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
		assertThat(start(1, browser()).requestId()).isNotEqualTo(original.requestId());
	}

	private SignInAdmission admission() {
		return new SignInAdmission(clock,
				new SignInAdmissionProperties(32, 32, Duration.ofSeconds(5), Duration.ofMinutes(10)), true);
	}

	private AuthService service(int instance) {
		return instance == 0 ? first : second;
	}

	private String browser() {
		Session session = firstSessions.createSession();
		firstSessions.save(session);
		return session.getId();
	}

	private PresentationRequest start(int instance, String browser) throws Exception {
		AtomicReference<PresentationRequest> result = new AtomicReference<>();
		request(instance, browser, (req, res) -> result.set(service(instance).startSignIn(req)));
		return result.get();
	}

	private void request(int instance, String browser, RequestAction action) throws Exception {
		var req = new MockHttpServletRequest();
		req.setCookies(new Cookie("SESSION", browser));
		var res = new MockHttpServletResponse();
		(instance == 0 ? firstFilter : secondFilter).doFilter(req, res,
				(wrapped, response) -> action.accept((HttpServletRequest) wrapped, (HttpServletResponse) response));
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
		repository.setFlushMode(FlushMode.IMMEDIATE);
		return (SessionRepository<Session>) (SessionRepository<?>) repository;
	}

	private SessionRepositoryFilter<Session> filter(SessionRepository<Session> repository) {
		var serializer = new DefaultCookieSerializer();
		serializer.setUseBase64Encoding(false);
		var resolver = new CookieHttpSessionIdResolver();
		resolver.setCookieSerializer(serializer);
		var filter = new SessionRepositoryFilter<>(repository);
		filter.setHttpSessionIdResolver(resolver);
		return filter;
	}

	private static void await(CountDownLatch latch) {
		try {
			if (!latch.await(5, TimeUnit.SECONDS)) {
				throw new IllegalStateException("Concurrent sign-in test was not released");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}

	@FunctionalInterface
	private interface RequestAction {
		void accept(HttpServletRequest request, HttpServletResponse response);
	}
}
