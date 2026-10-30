package com.unswsoc.backend.database;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class DatabaseMigrationConfiguration {

	@Bean
	FlywayMigrationStrategy databaseMigrationStrategy(
			@Value("${app.database.adopt-legacy:false}") boolean adoptLegacy) {
		return flyway -> LegacySchemaAdoption.migrate(flyway, adoptLegacy);
	}
}
