package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;

import com.unswsoc.backend.dto.SignInStartResponse;
import com.unswsoc.backend.proof.MembershipProofRequest;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Each action asks the wallet for a fixed set of claims. CredWorks then requests only those
 * claims as an SD-JWT presentation, so the wallet discloses nothing else. These lists are also
 * what the frontend shows the student before the QR code.
 */
class DisclosureProfileTest {

	/** Personal details no action needs, so no request may ever ask for them. */
	static final List<String> NEVER_REQUESTED = List.of("name", "given_name", "family_name", "email",
			"date_of_birth", "birthdate", "photo", "program", "programme", "address");

	@Test
	void signInAsksOnlyForEnrolmentInstitutionAndStudentIdentifier() {
		assertThat(PresentationProfile.STUDENT_SIGN_IN.credWorksName()).isEqualTo("education_sign_in");
		assertThat(PresentationProfile.STUDENT_SIGN_IN.requestedClaims())
				.containsExactly("enrolled", "institution_id", "student_id");
	}

	@Test
	void eligibilityAsksOnlyForEnrolmentAndInstitution() {
		assertThat(PresentationProfile.STUDENT_ELIGIBILITY.credWorksName()).isEqualTo("education_eligibility");
		assertThat(PresentationProfile.STUDENT_ELIGIBILITY.requestedClaims())
				.containsExactly("enrolled", "institution_id");
		assertThat(PresentationProfile.STUDENT_ELIGIBILITY.disclosesStudentId()).isFalse();
	}

	@Test
	void membershipChecksNeverAskForTheStudentIdentifier() {
		assertThat(MembershipProofRequest.CLAIMS).containsExactly("membership_id", "society_id", "member");
		assertThat(MembershipProofRequest.CLAIMS).doesNotContain("student_id", "institution_id");
	}

	@Test
	void noActionAsksForPersonalDetailsItDoesNotNeed() {
		Stream.concat(
				Stream.of(PresentationProfile.values()).flatMap(profile -> profile.requestedClaims().stream()),
				MembershipProofRequest.CLAIMS.stream())
				.forEach(claim -> assertThat(NEVER_REQUESTED).as(claim).doesNotContain(claim));
	}

	@Test
	void signInStartListsExactlyTheClaimsTheRequestAsksFor() {
		var request = new PresentationRequest("request-1", PresentationProfile.STUDENT_SIGN_IN,
				URI.create("openid4vp://authorize?request_uri=x"), Instant.parse("2026-11-17T00:02:00Z"), false);

		assertThat(SignInStartResponse.from(request).requestedClaims())
				.isEqualTo(PresentationProfile.STUDENT_SIGN_IN.requestedClaims());
	}
}
