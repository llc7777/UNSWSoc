package com.unswsoc.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.session.data.redis.RedisSessionMapper;
import org.springframework.session.data.redis.RedisSessionRepository;

@Configuration(proxyBeanMethods = false)
public class RedisSessionConfiguration {
	@Bean
	SessionRepositoryCustomizer<RedisSessionRepository> discardIncompleteSessions() {
		return repository -> {
			RedisSessionMapper mapper = new RedisSessionMapper();
			repository.setRedisSessionMapper((id, values) -> {
				try {
					return mapper.apply(id, values);
				} catch (IllegalStateException incomplete) {
					// Concurrent invalidation and an in-flight attribute write can leave a partial hash.
					// Delete through the repository so its configured namespace is preserved.
					repository.deleteById(id);
					return null;
				}
			});
		};
	}
}
