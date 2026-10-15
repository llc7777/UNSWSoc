package com.unswsoc.backend.vc;

/**
 * The single place the portal talks to EDU_VC (CredWorks). A credential check is two steps:
 * start a presentation request and show its wallet handoff, then poll for the result until it
 * is final. Implementations never report VALID unless EDU_VC verified the presentation.
 */
public interface VcPlatformClient {

	PresentationRequest startPresentation(PresentationProfile profile, String purpose);

	/** Returns PENDING until the wallet responds. A final result can be fetched only once. */
	PresentationResult fetchResult(String requestId);
}
