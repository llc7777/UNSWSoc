package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class RefusalCodesTest {

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", "INVALID_SIGNATURE", "RESULT_CONSUMED", "NOT_A_REAL_CODE"})
	void unlistedCodesAreInvalid(String code) {
		assertThat(RefusalCodes.statusFor(code)).isEqualTo(PresentationStatus.INVALID);
	}

	@ParameterizedTest
	@ValueSource(strings = {"RUNTIME_UNAVAILABLE", "EVIDENCE_STALE", "REQUEST_DEADLINE", "SESSION_ACCESS_DENIED"})
	void serviceProblemsAreFailures(String code) {
		assertThat(RefusalCodes.statusFor(code)).isEqualTo(PresentationStatus.FAILED);
	}

	@ParameterizedTest
	@CsvSource({"FRESHNESS_CHECK_FAILED, EXPIRED", "STATUS_CHECK_FAILED, REVOKED"})
	void timeAndStatusChecksMapToTheirClosestStatus(String code, PresentationStatus expected) {
		assertThat(RefusalCodes.statusFor(code)).isEqualTo(expected);
	}
}
