package com.unswsoc.backend.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import com.unswsoc.backend.entity.EventEligibility;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class ActivityTimeWindowValidationTest {

	private static final Instant START = Instant.parse("2035-01-01T00:00:00.000000001Z");
	private static ValidatorFactory factory;
	private static Validator validator;

	@BeforeAll
	static void initializeValidator() {
		factory = Validation.buildDefaultValidatorFactory();
		validator = factory.getValidator();
	}

	@AfterAll
	static void closeValidator() {
		factory.close();
	}

	@ParameterizedTest
	@ValueSource(longs = {-1_000, 0, 1, 499, 999})
	void refusesReversedEqualAndSubMicrosecondWindows(long durationNanos) {
		for (Object request : requests(START, START.plusNanos(durationNanos))) {
			assertThat(validator.validate(request)).as(request.getClass().getSimpleName())
					.singleElement().satisfies(violation ->
							assertThat(violation.getPropertyPath().toString()).isEqualTo("validTimeWindow"));
		}
	}

	@ParameterizedTest
	@ValueSource(longs = {1_000, 1_001, 1_000_000_000})
	void permitsWindowsOfAtLeastOneMicrosecond(long durationNanos) {
		for (Object request : requests(START, START.plusNanos(durationNanos))) {
			assertThat(validator.validate(request)).as(request.getClass().getSimpleName()).isEmpty();
		}
	}

	@Test
	void missingTimesAreHandledByTheirRequiredFieldConstraints() {
		for (Object request : requests(null, START)) {
			assertRequiredTimeOnly(request);
		}
		for (Object request : requests(START, null)) {
			assertRequiredTimeOnly(request);
		}
	}

	@Test
	void validationPropertiesAreNotPartOfTheJsonRequestContract() {
		ObjectMapper json = new ObjectMapper();
		for (Object request : requests(START, START.plusNanos(1_000))) {
			assertThat(json.writeValueAsString(request)).doesNotContain("validTimeWindow");
		}
	}

	private static void assertRequiredTimeOnly(Object request) {
		assertThat(validator.validate(request)).as(request.getClass().getSimpleName()).singleElement()
				.satisfies(violation -> assertThat(violation.getPropertyPath().toString())
						.isIn("startsAt", "endsAt", "opensAt", "closesAt"));
	}

	private static List<Object> requests(Instant start, Instant end) {
		return List.of(
				new EventRequest("Event", "J17", start, end, 40, EventEligibility.ALL_STUDENTS),
				new CreateVoteRequest("Vote", "Description", start, end, START.minusSeconds(1), List.of("Yes", "No")),
				new UpdateVoteRequest("Vote", "Description", start, end, START.minusSeconds(1), List.of("Yes", "No")));
	}
}
