package com.unswsoc.backend.credential;

/** Placeholder for the verifier from H18CBANANA-3/4. Tests mock this. */
public interface CredentialService {
	VerificationOutcome verify(String presentation);
}
