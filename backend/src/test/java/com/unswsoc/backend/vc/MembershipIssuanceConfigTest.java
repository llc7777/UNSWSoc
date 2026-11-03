package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class MembershipIssuanceConfigTest {

	private static final Instant NOW = Instant.parse("2036-01-01T00:00:00Z");
	private final Clock clock = mock(Clock.class);
	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withBean(Clock.class, () -> clock)
			.withUserConfiguration(MembershipIssuanceConfig.class);

	@BeforeEach
	void fixBusinessTime() {
		when(clock.instant()).thenReturn(NOW);
	}

	@Test
	void testModeProvidesExactlyOneSimulatedIssuerByDefault() {
		runner.run(context -> {
			assertThat(context).hasSingleBean(MembershipCredentialIssuer.class);
			assertThat(context.getBean(MembershipCredentialIssuer.class)).isInstanceOf(SimulatedMembershipCredentialIssuer.class);
		});
	}

	@Test
	void wiredSimulatedOffersExpireAtTheSharedClockDeadline() {
		runner.run(context -> {
			var issuer = context.getBean(MembershipCredentialIssuer.class);
			var request = new MembershipIssuanceRequest(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
					"test-membership-definition", "h".repeat(43), NOW, NOW.plusSeconds(3600), NOW.plusSeconds(600));
			var offer = issuer.startIssuance(request);
			when(clock.instant()).thenReturn(NOW.plusSeconds(599));
			assertThat(issuer.fetchIssuanceStatus(offer.issuanceId()).status()).isEqualTo(MembershipIssuanceStatus.PENDING);
			when(clock.instant()).thenReturn(NOW.plusSeconds(600));
			assertThat(issuer.fetchIssuanceStatus(offer.issuanceId()).status()).isEqualTo(MembershipIssuanceStatus.EXPIRED);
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
					assertThat(context.getBean(MembershipCredentialIssuer.class)).isInstanceOf(CredWorksMembershipCredentialIssuer.class)
							.extracting("clock").isSameAs(clock);
					assertThat(context).doesNotHaveBean(SimulatedMembershipCredentialIssuer.class);
				});
	}
}
