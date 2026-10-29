package com.unswsoc.backend.vc;

/** Real issuance must be configured and implemented before it can report any success. */
public class UnavailableMembershipCredentialIssuer implements MembershipCredentialIssuer {

	@Override
	public MembershipCredentialOffer startIssuance(MembershipIssuanceRequest request) {
		throw new VcPlatformException("Real membership credential issuance is not configured");
	}

	@Override
	public MembershipIssuanceResult fetchIssuanceStatus(String issuanceId) {
		throw new VcPlatformException("Real membership credential issuance is not configured");
	}
}
