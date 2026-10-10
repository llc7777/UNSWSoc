package com.unswsoc.backend.vc;

import java.net.http.HttpClient;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Picks the EDU_VC client from unswsoc.vc.mode: "simulated" (the default, test mode) or
 * "credworks" (a real CredWorks partner runtime).
 */
@Configuration
@EnableConfigurationProperties(CredWorksProperties.class)
class VcPlatformConfig {

	private static final Logger log = LoggerFactory.getLogger(VcPlatformConfig.class);

	@Bean
	@ConditionalOnProperty(name = "unswsoc.vc.mode", havingValue = "simulated", matchIfMissing = true)
	SimulatedVcPlatformClient simulatedVcPlatformClient() {
		log.warn("EDU_VC test mode is on: every credential check is simulated");
		return new SimulatedVcPlatformClient(Clock.systemUTC());
	}

	@Bean
	@ConditionalOnProperty(name = "unswsoc.vc.mode", havingValue = "credworks")
	CredWorksVcPlatformClient credWorksVcPlatformClient(CredWorksProperties properties) {
		if (isBlank(properties.managementUrl()) || isBlank(properties.managementToken())) {
			throw new IllegalStateException(
					"unswsoc.vc.mode=credworks needs VC_MANAGEMENT_URL and VC_MANAGEMENT_TOKEN to be set");
		}
		HttpClient httpClient = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(properties.timeout());
		RestClient http = RestClient.builder()
				.baseUrl(properties.managementUrl())
				.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.managementToken())
				.requestFactory(requestFactory)
				.build();
		return new CredWorksVcPlatformClient(http);
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}
}
