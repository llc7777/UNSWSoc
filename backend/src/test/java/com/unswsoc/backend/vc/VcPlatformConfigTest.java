package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;

class VcPlatformConfigTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withBean(VcRequestStore.class, TestVcRequestStore::new)
			.withUserConfiguration(VcPlatformConfig.class);
	private final ApplicationContextRunner trusted = runner.withPropertyValues(
			"unswsoc.vc.credworks.trust.institution-id=unsw",
			"unswsoc.vc.credworks.trust.issuer-did=did:web:issuer.test",
			"unswsoc.vc.credworks.trust.verifier-did=did:web:verifier.test",
			"unswsoc.vc.credworks.trust.issuer-key-thumbprint=" + "i".repeat(43),
			"unswsoc.vc.credworks.trust.verifier-key-thumbprint=" + "v".repeat(43));

	@Test
	void testModeIsTheDefault() {
		runner.run(context -> assertThat(context.getBean(VcPlatformClient.class))
				.isInstanceOf(SimulatedVcPlatformClient.class));
	}

	@Test
	void simulatedWalletIsOpenOnlyInTestMode() {
		runner.run(context -> assertThat(context).hasSingleBean(WebSecurityCustomizer.class));
		trusted.withPropertyValues(
						"unswsoc.vc.mode=credworks",
						"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
						"unswsoc.vc.credworks.management-token=test-token")
				.run(context -> assertThat(context).doesNotHaveBean(WebSecurityCustomizer.class));
	}

	@Test
	void credWorksModeUsesTheRealClient() {
		trusted.withPropertyValues(
						"unswsoc.vc.mode=credworks",
						"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
						"unswsoc.vc.credworks.management-token=test-token")
				.run(context -> assertThat(context.getBean(VcPlatformClient.class))
						.isInstanceOf(CredWorksVcPlatformClient.class));
	}

	@Test
	void credWorksModeRefusesToStartWithoutConnectionSettings() {
		runner.withPropertyValues("unswsoc.vc.mode=credworks")
				.run(context -> assertThat(context).hasFailed());
	}

	@Test
	void credWorksModeRefusesToStartWithoutTrustSettings() {
		runner.withPropertyValues("unswsoc.vc.mode=credworks",
				"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
				"unswsoc.vc.credworks.management-token=test-token")
				.run(context -> assertThat(context).hasFailed());
	}

	@Test
	void invalidKeyPinPreventsStartup() {
		trusted.withPropertyValues("unswsoc.vc.mode=credworks",
				"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
				"unswsoc.vc.credworks.management-token=test-token",
				"unswsoc.vc.credworks.trust.issuer-key-thumbprint=invalid")
				.run(context -> assertThat(context).hasFailed());
	}
}
