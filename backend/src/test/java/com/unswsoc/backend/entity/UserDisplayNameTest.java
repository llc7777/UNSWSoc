package com.unswsoc.backend.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UserDisplayNameTest {

	@Test
	void newSignInAccountNeedsADisplayName() {
		assertThat(User.forStudentId("z1234567").needsDisplayName()).isTrue();
	}

	@Test
	void validNameIsSavedTrimmedAndNoLongerNeeded() {
		User user = User.forStudentId("z1234567");

		user.changeDisplayName("  Alex   N.  ");

		assertThat(user.getDisplayName()).isEqualTo("Alex N.");
		assertThat(user.needsDisplayName()).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = {"O'Brien", "Mary-Jane", "J. Smith", "Zoë", "Zoe\u0308", "李明"})
	void namesWithAccentsAndPunctuationAreAllowed(String name) {
		User user = User.forStudentId("z1234567");

		user.changeDisplayName(name);

		assertThat(user.getDisplayName()).isEqualTo(name);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "   ", "A", "z1234567", "Alex 2", "-Alex", "alex@unsw", "unsw STUDENT",
			"\u034F\u034F"})
	void invalidNamesAreRefused(String name) {
		User user = User.forStudentId("z1234567");

		assertThatThrownBy(() -> user.changeDisplayName(name)).isInstanceOf(IllegalArgumentException.class);
		assertThat(user.needsDisplayName()).isTrue();
	}

	@Test
	void overlongNameIsRefused() {
		User user = User.forStudentId("z1234567");

		assertThatThrownBy(() -> user.changeDisplayName("A".repeat(51)))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
