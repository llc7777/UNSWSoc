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
	void realModeNeverProvidesSimulatedMembershipIssuance() {
		runner.withPropertyValues("unswsoc.vc.mode=credworks").run(context -> {
			assertThat(context).hasSingleBean(MembershipCredentialIssuer.class);
			assertThat(context.getBean(MembershipCredentialIssuer.class)).isInstanceOf(UnavailableMembershipCredentialIssuer.class);
			assertThat(context).doesNotHaveBean(SimulatedMembershipCredentialIssuer.class);
		});
	}
}
