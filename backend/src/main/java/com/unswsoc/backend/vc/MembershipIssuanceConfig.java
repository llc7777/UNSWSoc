package com.unswsoc.backend.vc;

import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Issuance wiring is independent of sign-in verification and its trust configuration. */
@Configuration
class MembershipIssuanceConfig {

	@Bean
	@ConditionalOnProperty(name = "unswsoc.vc.mode", havingValue = "simulated", matchIfMissing = true)
	SimulatedMembershipCredentialIssuer simulatedMembershipCredentialIssuer() {
		return new SimulatedMembershipCredentialIssuer(Clock.systemUTC());
	}

	@Bean
	@ConditionalOnProperty(name = "unswsoc.vc.mode", havingValue = "credworks")
	MembershipCredentialIssuer unavailableMembershipCredentialIssuer() {
		return new UnavailableMembershipCredentialIssuer();
	}
}
