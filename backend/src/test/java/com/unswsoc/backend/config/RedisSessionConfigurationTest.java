package com.unswsoc.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.session.data.redis.autoconfigure.SessionDataRedisProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.session.FlushMode;
import org.springframework.session.SaveMode;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = "app.seed.enabled=false")
class RedisSessionConfigurationTest {

	private static final String NAMESPACE = "unswsoc:test:session-binding:" + UUID.randomUUID();

	@Autowired SessionDataRedisProperties properties;
	@Autowired SessionRepository<? extends Session> sessions;
	@Autowired StringRedisTemplate redis;

	@DynamicPropertySource
	static void sessionNamespace(DynamicPropertyRegistry registry) {
		// Exercise application.yaml's namespace placeholder without overriding the binding prefix.
		registry.add("SPRING_SESSION_REDIS_NAMESPACE", () -> NAMESPACE);
	}

	@Test
	void applicationSettingsBindToTheSupportedBootProperties() {
		assertThat(properties.getNamespace()).isEqualTo(NAMESPACE);
		assertThat(properties.getFlushMode()).isEqualTo(FlushMode.IMMEDIATE);
		assertThat(properties.getSaveMode()).isEqualTo(SaveMode.ON_SET_ATTRIBUTE);
	}

	@Test
	void autoConfiguredRepositoryUsesTheNamespaceAndFlushesAttributeChangesImmediately() {
		var session = sessions.createSession();
		try {
			// Another request must see changes before this request calls save.
			session.setAttribute("binding-probe", "first");
			assertThat(redis.hasKey(NAMESPACE + ":sessions:" + session.getId())).isTrue();
			assertThat(redis.hasKey("spring:session:sessions:" + session.getId())).isFalse();
			var separatelyLoaded = sessions.findById(session.getId());
			assertThat(separatelyLoaded).isNotNull();
			assertThat(separatelyLoaded.<String>getAttribute("binding-probe")).isEqualTo("first");

			session.setAttribute("binding-probe", "second");
			assertThat(sessions.findById(session.getId()).<String>getAttribute("binding-probe"))
					.isEqualTo("second");
			session.removeAttribute("binding-probe");
			assertThat(sessions.findById(session.getId()).getAttributeNames()).doesNotContain("binding-probe");
		} finally {
			sessions.deleteById(session.getId());
			redis.delete("spring:session:sessions:" + session.getId());
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"creationTime", "lastAccessedTime", "maxInactiveInterval"})
	void aPartiallyDeletedSessionIsDiscardedWithoutTouchingAnotherNamespace(String missingField) {
		var session = sessions.createSession();
		String key = NAMESPACE + ":sessions:" + session.getId();
		String defaultKey = "spring:session:sessions:" + session.getId();
		try {
			session.setAttribute("binding-probe", "partial");
			redis.opsForHash().put(defaultKey, "namespace-probe", "keep");
			// An in-flight attribute write can recreate only part of a concurrently deleted session hash.
			assertThat(redis.opsForHash().delete(key, missingField)).isEqualTo(1);

			assertThat(sessions.findById(session.getId())).isNull();
			assertThat(redis.hasKey(key)).isFalse();
			assertThat(redis.opsForHash().get(defaultKey, "namespace-probe")).isEqualTo("keep");
		} finally {
			sessions.deleteById(session.getId());
			redis.delete(defaultKey);
		}
	}
}
