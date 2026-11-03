package com.unswsoc.backend.vc;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

/** Issuance wiring is independent of sign-in verification and its trust configuration. */
@Configuration
class MembershipIssuanceConfig {

	@Bean
	@ConditionalOnProperty(name = "unswsoc.vc.mode", havingValue = "simulated", matchIfMissing = true)
	SimulatedMembershipCredentialIssuer simulatedMembershipCredentialIssuer(Clock clock) {
		return new SimulatedMembershipCredentialIssuer(clock);
	}

	@Bean
	@ConditionalOnProperty(name = "unswsoc.vc.mode", havingValue = "credworks")
	MembershipCredentialIssuer credWorksMembershipCredentialIssuer(Environment environment, Clock clock,
			@Value("${unswsoc.membership-issuance.enabled:false}") boolean enabled) {
		if (!enabled) {
			return new UnavailableMembershipCredentialIssuer();
		}
		String url = environment.getRequiredProperty("unswsoc.membership-issuance.management-url");
		String token = environment.getRequiredProperty("unswsoc.membership-issuance.management-token");
		String origin = environment.getRequiredProperty("unswsoc.membership-issuance.issuer-origin");
		String configuration = environment.getRequiredProperty("unswsoc.membership-issuance.configuration-id");
		if (url.isBlank() || token.isBlank() || origin.isBlank() || configuration.isBlank()) {
			throw new IllegalArgumentException("Real membership issuance requires protected runtime configuration");
		}
		var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build());
		factory.setReadTimeout(Duration.ofSeconds(5));
		return new CredWorksMembershipCredentialIssuer(RestClient.builder().baseUrl(url)
				.defaultHeader("Authorization", "Bearer " + token).requestFactory(factory).build(),
				URI.create(origin), clock);
	}
}
