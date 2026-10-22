package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;

class VcPlatformConfigTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(VcPlatformConfig.class);

	@Test
	void testModeIsTheDefault() {
		runner.run(context -> assertThat(context.getBean(VcPlatformClient.class))
				.isInstanceOf(SimulatedVcPlatformClient.class));
	}

	@Test
	void simulatedModeProvidesTheMembershipIssuer() {
		runner.run(context -> {
			assertThat(context).hasSingleBean(MembershipCredentialIssuer.class);
			assertThat(context.getBean(MembershipCredentialIssuer.class)).isInstanceOf(SimulatedMembershipCredentialIssuer.class);
		});
	}

	@Test
	void realModeNeverProvidesSimulatedMembershipIssuance() {
		runner.withPropertyValues("unswsoc.vc.mode=credworks",
				"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
				"unswsoc.vc.credworks.management-token=test-token")
				.run(context -> {
					assertThat(context).hasSingleBean(MembershipCredentialIssuer.class);
					assertThat(context.getBean(MembershipCredentialIssuer.class)).isInstanceOf(UnavailableMembershipCredentialIssuer.class);
					assertThat(context).doesNotHaveBean(SimulatedMembershipCredentialIssuer.class);
				});
	}

	@Test
	void simulatedWalletIsOpenOnlyInTestMode() {
		runner.run(context -> assertThat(context).hasSingleBean(WebSecurityCustomizer.class));
		runner.withPropertyValues(
						"unswsoc.vc.mode=credworks",
						"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
						"unswsoc.vc.credworks.management-token=test-token")
				.run(context -> assertThat(context).doesNotHaveBean(WebSecurityCustomizer.class));
	}

	@Test
	void credWorksModeUsesTheRealClient() {
		runner.withPropertyValues(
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
}
