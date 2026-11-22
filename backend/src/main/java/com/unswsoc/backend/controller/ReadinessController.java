package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;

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

@Tag(name = "Readiness", description = "Anonymous infrastructure readiness after migrations and application runners complete.")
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
	@Operation(summary = "Check backend database and Redis readiness",
			description = "Anonymous probe. Ready only after application runners complete and both PostgreSQL and Redis respond. Connection "
					+ "details are never included.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Application, PostgreSQL and Redis are ready.",
						content = @Content(mediaType = "application/json", schema = @Schema(type = "object", example = "{\"status\":\"ready\"}"))),
				@ApiResponse(responseCode = "503", description = "The application is starting or a required database or Redis check failed.",
						content = @Content(mediaType = "application/json", schema = @Schema(type = "object", example = "{\"status\":\"starting\"}")))
			})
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
