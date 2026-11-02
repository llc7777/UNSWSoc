package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class MembershipIssuanceConfigTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(MembershipIssuanceConfig.class);

	@Test
	void testModeProvidesExactlyOneSimulatedIssuerByDefault() {
		runner.run(context -> {
			assertThat(context).hasSingleBean(MembershipCredentialIssuer.class);
			assertThat(context.getBean(MembershipCredentialIssuer.class)).isInstanceOf(SimulatedMembershipCredentialIssuer.class);
		});
	}

	@Test
	void realModeRequiresItsOwnIssuerConfigurationAndNeverSimulates() {
		runner.withPropertyValues("unswsoc.vc.mode=credworks").run(context -> {
			assertThat(context).hasSingleBean(MembershipCredentialIssuer.class);
			assertThat(context.getBean(MembershipCredentialIssuer.class)).isInstanceOf(UnavailableMembershipCredentialIssuer.class);
			assertThat(context).doesNotHaveBean(SimulatedMembershipCredentialIssuer.class);
		});
		var enabled = runner.withPropertyValues("unswsoc.vc.mode=credworks",
				"unswsoc.membership-issuance.enabled=true",
				"unswsoc.membership-issuance.configuration-id=society_membership",
				"unswsoc.membership-issuance.issuer-origin=https://membership.example");
		// Education credentials must never silently authorize membership issuance.
		enabled.withPropertyValues("unswsoc.vc.credworks.management-url=https://education.example",
				"unswsoc.vc.credworks.management-token=education-test-token")
				.run(context -> assertThat(context).hasFailed());
		// A separate issuer works without any Education management connection settings.
		enabled.withPropertyValues("unswsoc.membership-issuance.management-url=https://membership-management.example",
				"unswsoc.membership-issuance.management-token=membership-test-token").run(context -> {
					assertThat(context).hasSingleBean(MembershipCredentialIssuer.class);
					assertThat(context.getBean(MembershipCredentialIssuer.class)).isInstanceOf(CredWorksMembershipCredentialIssuer.class);
					assertThat(context).doesNotHaveBean(SimulatedMembershipCredentialIssuer.class);
				});
	}
}
