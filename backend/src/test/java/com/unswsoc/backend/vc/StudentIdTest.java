package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class StudentIdTest {

	@ParameterizedTest
	@ValueSource(strings = {"z1234567", "Z1234567", "  z1234567  ", "\tZ1234567\n", " z1234567 "})
	void equivalentVariantsStandardiseToOneCanonicalId(String disclosed) {
		assertThat(StudentId.parse(disclosed)).isEqualTo("z1234567");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "\t\n", "   "})
	void missingValuesAreReportedAsMissing(String raw) {
		assertProblem(raw, StudentId.Problem.MISSING);
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"1234567", "z123456", "z12345a7", "z 123456", "z-123456", "zz234567", "x1234567", "zabcdefg",
		"z１２３４５６７", "z123456\u0000", "z123_567",	})
	void wrongShapeIsInvalidFormat(String raw) {
		assertProblem(raw, StudentId.Problem.INVALID_FORMAT);
	}

	@ParameterizedTest
	@ValueSource(strings = {"z12345678", "z123456789012345678901234567890", "z1234567 z1234567"})
	void overlengthIsTooLong(String raw) {
		assertProblem(raw, StudentId.Problem.TOO_LONG);
	}

	@Test
	void exceptionNeverCarriesTheOffendingValue() {
		assertThatThrownBy(() -> StudentId.parse("z9999999999"))
				.isInstanceOf(StudentId.InvalidException.class)
				.hasMessageNotContaining("9999");
	}

	@Test
	void nonBreakingSpaceIsNotWhitespaceSoItIsRejectedRatherThanGuessedAt() {
		assertThatThrownBy(() -> StudentId.parse(" z1234567")).isInstanceOf(StudentId.InvalidException.class);
	}

	@Test
	void parsingIsIdempotent() {
		assertThat(StudentId.parse(StudentId.parse(" Z1234567 "))).isEqualTo("z1234567");
	}

	private static void assertProblem(String raw, StudentId.Problem expected) {
		assertThatThrownBy(() -> StudentId.parse(raw))
				.isInstanceOfSatisfying(StudentId.InvalidException.class, e -> assertThat(e.problem()).isEqualTo(expected));
	}
}
