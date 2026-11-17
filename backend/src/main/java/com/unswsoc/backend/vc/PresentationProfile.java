package com.unswsoc.backend.vc;

import java.util.List;

/** The claims a presentation request asks for, shown to the student before the QR code. */
public enum PresentationProfile {
	STUDENT_SIGN_IN("education_sign_in", List.of("enrolled", "institution_id", "student_id")),
	STUDENT_ELIGIBILITY("education_eligibility", List.of("enrolled", "institution_id"));

	private final String credWorksName;
	private final List<String> requestedClaims;

	PresentationProfile(String credWorksName, List<String> requestedClaims) {
		this.credWorksName = credWorksName;
		this.requestedClaims = requestedClaims;
	}

	public String credWorksName() {
		return credWorksName;
	}

	public List<String> requestedClaims() {
		return requestedClaims;
	}

	public boolean disclosesStudentId() {
		return requestedClaims.contains("student_id");
	}
}
