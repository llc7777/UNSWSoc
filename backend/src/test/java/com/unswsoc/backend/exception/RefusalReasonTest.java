package com.unswsoc.backend.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RefusalReasonTest {

	@Test
	void freshnessFailureNamesTheCheckNotExpiry() {
		assertThat(RefusalReason.EXPIRED.message())
				.isEqualTo("Validity/freshness check failed")
				.doesNotContainIgnoringCase("expired");
	}

	@Test
	void statusFailureNamesTheCheckNotRevocation() {
		assertThat(RefusalReason.REVOKED.message())
				.isEqualTo("Credential status check failed")
				.doesNotContainIgnoringCase("revoked");
	}
}
