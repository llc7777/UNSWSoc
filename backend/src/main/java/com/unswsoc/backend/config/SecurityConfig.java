package com.unswsoc.backend.config;

import com.unswsoc.backend.service.UserService;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

@Configuration
@EnableMethodSecurity // enables @PreAuthorize
public class SecurityConfig {

	@Bean
	CookieSerializer sessionCookieSerializer(
			@Value("${server.servlet.session.cookie.name:JSESSIONID}") String name,
			@Value("${server.servlet.session.cookie.secure:true}") boolean secure,
			@Value("${server.servlet.session.cookie.same-site:lax}") String sameSite) {
		DefaultCookieSerializer cookies = new DefaultCookieSerializer();
		cookies.setCookieName(name);
		cookies.setCookiePath("/");
		cookies.setUseHttpOnlyCookie(true);
		cookies.setUseSecureCookie(secure);
		cookies.setSameSite(sameSite);
		return cookies;
	}

	@Bean
	SecurityContextRepository securityContextRepository() {
		return new HttpSessionSecurityContextRepository();
	}

	@Bean
	CookieCsrfTokenRepository csrfTokenRepository() {
		// Cookie token: XSRF-TOKEN readable by JS, sent back as X-XSRF-TOKEN.
		return CookieCsrfTokenRepository.withHttpOnlyFalse();
	}

	/**
	 * Sign-in builds the session by hand, which skips Spring's session authentication strategy. This
	 * issues a fresh XSRF-TOKEN when the session becomes authenticated (the session ID is rotated too).
	 * The handler must match the one in the filter chain below. Clients must re-read the cookie after
	 * sign-in instead of caching the token from before it.
	 */
	@Bean
	SessionAuthenticationStrategy signInSessionStrategy(CookieCsrfTokenRepository tokens) {
		var csrf = new CsrfAuthenticationStrategy(tokens);
		csrf.setRequestHandler(new CsrfTokenRequestAttributeHandler());
		return (authentication, request, response) -> {
			csrf.onAuthentication(authentication, request, response);
			// The strategy only registers the new token lazily. Read it so the cookie is written now.
			if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
				token.getToken();
			}
		};
	}

	@Bean
	SecurityFilterChain api(HttpSecurity http, JsonAuthHandlers json, SecurityContextRepository contexts,
			CookieCsrfTokenRepository csrfTokens, UserService users,
			@Value("${server.servlet.session.cookie.name:JSESSIONID}") String sessionCookieName) throws Exception {
		http
			// Plain (non-XOR) handler because the SPA echoes the raw cookie value.
			.csrf(csrf -> csrf
				.csrfTokenRepository(csrfTokens)
				.csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
			.addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
			// Once the session's context is loaded and before any authorization decision.
			.addFilterAfter(new RoleRefreshFilter(users), SecurityContextHolderFilter.class)

			.authorizeHttpRequests(auth -> auth
				// Spring's /error re-dispatch (used for 400s and 404s) is not a client request. Without
				// this a signed-out caller's bad request is reported as 401 instead of 400.
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers(HttpMethod.POST, "/auth/signin/start", "/auth/signin/result").permitAll()
				.requestMatchers(HttpMethod.GET, "/auth/csrf").permitAll()
				.requestMatchers(HttpMethod.GET, "/internal/ready").permitAll()
				.requestMatchers("/admin/**").hasRole("ADMIN")
				.requestMatchers("/executive/**").hasRole("EXECUTIVE")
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
				.deleteCookies(sessionCookieName)
				.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))

			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable);

		return http.build();
	}
}
