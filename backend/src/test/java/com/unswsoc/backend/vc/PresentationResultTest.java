package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class PresentationResultTest {

	private static final VerifiedClaims CLAIMS = new VerifiedClaims(true, "unsw", "z1234567");

	@Test
	void validResultCarriesClaims() {
		PresentationResult result = PresentationResult.valid(CLAIMS, false);

		assertThat(result.isValid()).isTrue();
		assertThat(result.claims()).isEqualTo(CLAIMS);
	}

	@ParameterizedTest
	@EnumSource(value = PresentationStatus.class, names = "VALID", mode = EnumSource.Mode.EXCLUDE)
	void nonValidResultCannotCarryClaims(PresentationStatus status) {
		assertThatThrownBy(() -> new PresentationResult(status, CLAIMS, "X", false))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void validResultRequiresClaims() {
		assertThatThrownBy(() -> new PresentationResult(PresentationStatus.VALID, null, null, false))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void claimsAreRedactedWhenPrinted() {
		assertThat(CLAIMS.toString()).doesNotContain("z1234567").doesNotContain("unsw");
	}
}
