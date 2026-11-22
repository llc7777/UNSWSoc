package com.unswsoc.backend.vc;

import com.unswsoc.backend.service.SignInAdmission;
import com.unswsoc.backend.service.SignInAdmissionProperties;
import java.net.http.HttpClient;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * Picks the EDU_VC client from unswsoc.vc.mode: "simulated" (the default, test mode) or
 * "credworks" (a real CredWorks partner runtime).
 */
@Configuration
@EnableConfigurationProperties({CredWorksProperties.class, CredWorksTrust.class, SignInAdmissionProperties.class})
class VcPlatformConfig {

	private static final Logger log = LoggerFactory.getLogger(VcPlatformConfig.class);

	@Bean
	SignInAdmission signInAdmission(SignInAdmissionProperties properties,
			@Value("${unswsoc.vc.mode:simulated}") String mode, Clock clock) {
		return new SignInAdmission(clock, properties, "credworks".equals(mode));
	}

	@Bean
	@ConditionalOnProperty(name = "unswsoc.vc.mode", havingValue = "simulated", matchIfMissing = true)
	SimulatedVcPlatformClient simulatedVcPlatformClient(VcRequestStore requests, Clock clock) {
		log.warn("EDU_VC test mode is on: every credential check is simulated");
		return new SimulatedVcPlatformClient(clock, requests);
	}

	/**
	 * Test mode only: the simulated wallet is used by someone who is not signed in yet, so its
	 * endpoint skips Spring Security. It never exists in credworks mode.
	 */
	@Bean
	@ConditionalOnProperty(name = "unswsoc.vc.mode", havingValue = "simulated", matchIfMissing = true)
	WebSecurityCustomizer simulatedWalletIsPublic() {
		return web -> web.ignoring().requestMatchers("/simulated-wallet/**");
	}

	@Bean
	@ConditionalOnProperty(name = "unswsoc.vc.mode", havingValue = "credworks")
	CredWorksVcPlatformClient credWorksVcPlatformClient(CredWorksProperties properties,
			VcRequestStore requests, CredWorksTrust trust, Clock clock) {
		if (!StringUtils.hasText(properties.managementUrl()) || !StringUtils.hasText(properties.managementToken())) {
			throw new IllegalStateException(
					"unswsoc.vc.mode=credworks needs VC_MANAGEMENT_URL and VC_MANAGEMENT_TOKEN to be set");
		}
		trust.requireConfigured();
		HttpClient httpClient = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(properties.timeout());
		RestClient http = RestClient.builder()
				.baseUrl(properties.managementUrl())
				.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.managementToken())
				.requestFactory(requestFactory)
				.build();
		return new CredWorksVcPlatformClient(http, clock, requests, trust);
	}
}
