package com.unswsoc.backend.security;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

@Configuration
@EnableMethodSecurity // enables @PreAuthorize
public class SecurityConfig {

	@Bean
	SecurityContextRepository securityContextRepository() {
		return new HttpSessionSecurityContextRepository();
	}

	@Bean
	SecurityFilterChain api(HttpSecurity http, JsonAuthHandlers json, SecurityContextRepository contexts)
			throws Exception {
		http
			// Cookie token: XSRF-TOKEN readable by JS, sent back as X-XSRF-TOKEN.
			// Plain (non-XOR) handler because the SPA echoes the raw cookie value.
			.csrf(csrf -> csrf
				.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
				.csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
			.addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)

			.authorizeHttpRequests(auth -> auth
				// Spring's /error re-dispatch (used for 400s and 404s) is not a client request. Without
				// this a signed-out caller's bad request is reported as 401 instead of 400.
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers(HttpMethod.POST, "/auth/signin/start", "/auth/signin/result").permitAll()
				.requestMatchers(HttpMethod.GET, "/auth/csrf").permitAll()
				.requestMatchers("/admin/**").hasRole("ADMIN")
				.anyRequest().authenticated())

			.securityContext(c -> c.securityContextRepository(contexts))

			.exceptionHandling(e -> e
				.authenticationEntryPoint(json) // 401 JSON
				.accessDeniedHandler(json))     // 403 JSON

			// Server-side invalidation: old JSESSIONID maps to nothing afterwards -> 401.
			.logout(l -> l
				.logoutUrl("/auth/logout") // POST only while CSRF is on
				.invalidateHttpSession(true)
				.clearAuthentication(true)
				.deleteCookies("JSESSIONID")
				.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))

			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable);

		return http.build();
	}
}
