package com.unswsoc.backend.credential;

import org.springframework.stereotype.Service;

/**
 * Placeholder until the supplied VC SDK is integrated (H18CBANANA-3/4). Every sign-in is
 * refused as UNVERIFIABLE so the app can start without granting access. Delete this class
 * when the real CredentialService is added.
 */
@Service
public class UnavailableCredentialService implements CredentialService {

	@Override
	public VerificationOutcome verify(String presentation) {
		throw new UnsupportedOperationException("VC SDK not integrated yet");
	}
}
