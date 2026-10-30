package com.unswsoc.backend.controller;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.sql.DataSource;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReadinessController {

	private final AtomicBoolean ready = new AtomicBoolean();
	private final DataSource database;
	private final RedisConnectionFactory redis;

	public ReadinessController(DataSource database, RedisConnectionFactory redis) {
		this.database = database;
		this.redis = redis;
	}

	@EventListener(ApplicationReadyEvent.class)
	public void markReady() {
		// Application runners, including transactional seeding, have completed.
		ready.set(true);
	}

	@GetMapping("/internal/ready")
	public ResponseEntity<Map<String, String>> readiness() {
		if (ready.get()) {
			try (var connection = database.getConnection();
					var statement = connection.prepareStatement("SELECT 1");
					var cache = redis.getConnection()) {
				statement.execute();
				if ("PONG".equals(cache.ping())) {
					return ResponseEntity.ok(Map.of("status", "ready"));
				}
			} catch (Exception ignored) {
				// Health responses never expose connection strings or credentials.
			}
		}
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("status", "starting"));
	}
}
