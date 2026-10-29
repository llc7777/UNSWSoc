package com.unswsoc.backend.vc;

/**
 * Membership issuance boundary (H18CBANANA-12), separate from presentation verification.
 * Callers must first authorize an active approved membership and its intended wallet holder.
 * Neither an offer nor an ISSUED result proves current membership or wallet storage.
 */
public interface MembershipCredentialIssuer {

	/**
	 * Reuse the server-owned operation ID and identical input for retries. An expired or failed
	 * operation is not silently replaced. A deliberate new attempt needs a new authorized operation.
	 * Implementations must throw VcPlatformException when service availability is uncertain.
	 */
	MembershipCredentialOffer startIssuance(MembershipIssuanceRequest request);

	/** Repeatable status read. This never returns credential bytes or consumes a credential. */
	MembershipIssuanceResult fetchIssuanceStatus(String issuanceId);
}
