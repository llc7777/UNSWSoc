package com.unswsoc.backend.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@Profile("dev & !prod & !production")
public class DevOpenApiConfiguration {

	@Bean
	public OpenAPI unswsocOpenApi() {
		return new OpenAPI().info(new Info()
				.title("UNSWSoc")
				.version("0.0.1-SNAPSHOT")
				.description("Proof of concept portal for UNSW student societies using fictional development data."));
	}

	@Bean
	@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
	public SecurityFilterChain developmentSecurityFilterChain(HttpSecurity http) throws Exception {
		// Keep application endpoints protected while allowing developers to open the API documentation.
		http.authorizeHttpRequests(authorize -> authorize
				.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
				.anyRequest().authenticated())
				.httpBasic(Customizer.withDefaults())
				.formLogin(Customizer.withDefaults());
		return http.build();
	}
}
