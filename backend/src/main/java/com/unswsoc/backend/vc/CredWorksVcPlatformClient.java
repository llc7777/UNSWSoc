package com.unswsoc.backend.vc;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Talks to a CredWorks partner runtime's management API (see credworks.xyz/developers/api).
 * The RestClient must already carry the management base URL and bearer token. Session IDs and
 * correlation capabilities stay in server-side Redis; callers only see our own request ID.
 */
public class CredWorksVcPlatformClient implements VcPlatformClient {

	private static final Logger log = LoggerFactory.getLogger(CredWorksVcPlatformClient.class);
	private static final String CAPABILITY_HEADER = "X-Session-Capability";
	private static final String RESULT_PENDING = "RESULT_PENDING";

	private static final Duration PROCESSING_LEASE = Duration.ofSeconds(30);

	private final RestClient http;
	private final Clock clock;
	private final VcRequestStore sessions;
	private final CredWorksTrust trust;

	public CredWorksVcPlatformClient(RestClient http, Clock clock, VcRequestStore sessions, CredWorksTrust trust) {
		trust.requireConfigured();
		this.http = http;
		this.clock = clock;
		this.sessions = sessions;
		this.trust = trust;
	}

	@Override
	public PresentationRequest startPresentation(PresentationProfile profile, String purpose) {
		Instant startedAt = clock.instant();
		String requestId = UUID.randomUUID().toString();
		CreatedSession created;
		try {
			created = http.post()
					.uri("/management/sessions")
					.body(new CreateSessionBody(profile.credWorksName(), requestId, purpose))
					.retrieve()
					.body(CreatedSession.class);
		} catch (RestClientException e) {
			log.warn("event=vc_start_failed code={}", errorCode(e));
			throw new VcPlatformException("EDU_VC could not start a presentation request", e);
		}
		if (created == null || !requestId.equals(created.interactionId())) {
			throw new VcPlatformException("EDU_VC returned a session for a different request");
		}
		if (!created.isComplete()) {
			throw new VcPlatformException("EDU_VC returned an incomplete session");
		}
		Instant expiresAt = Instant.ofEpochSecond(created.expiresAt());
		if (!clock.instant().isBefore(expiresAt)) {
			throw new VcPlatformException("EDU_VC returned an expired session");
		}
		sessions.create(requestId, new VcRequestStore.Request(profile, startedAt, expiresAt, false,
				created.sessionId(), created.capability(), null, null));
		return new PresentationRequest(requestId, profile, created.activationUri(), expiresAt, false);
	}

	@Override
	public PresentationResult fetchResult(String requestId) {
		VcRequestStore.Claim claim = sessions.claim(requestId, clock.instant(), PROCESSING_LEASE);
		if (claim.state() != VcRequestStore.State.CLAIMED) {
			return unavailable(claim.state(), false);
		}
		PresentationResult result = consumeResult(requestId, claim.request());
		if (result.status() == PresentationStatus.PENDING) {
			return sessions.release(requestId, claim.owner(), clock.instant())
					? result : unavailable(VcRequestStore.State.UNCERTAIN, false);
		}
		if ("RUNTIME_UNAVAILABLE".equals(result.reasonCode())) {
			// The provider may have consumed its result before the connection failed.
			sessions.uncertain(requestId, claim.owner(), clock.instant());
			return result;
		}
		return sessions.complete(requestId, claim.owner(), clock.instant())
				? result : unavailable(VcRequestStore.State.UNCERTAIN, false);
	}

	static PresentationResult unavailable(VcRequestStore.State state, boolean simulated) {
		return switch (state) {
			case BUSY -> PresentationResult.pending(simulated);
			case EXPIRED -> PresentationResult.refused(PresentationStatus.TIMED_OUT, "SESSION_EXPIRED", simulated);
			case UNCERTAIN -> PresentationResult.refused(PresentationStatus.FAILED, "RESULT_UNCERTAIN", simulated);
			default -> PresentationResult.refused(PresentationStatus.INVALID, "REQUEST_NOT_FOUND", simulated);
		};
	}

	/** CredWorks answers RESULT_PENDING until the wallet responds, so one call covers polling too. */
	private PresentationResult consumeResult(String requestId, VcRequestStore.Request session) {
		ResultBody body;
		try {
			body = http.post()
					.uri("/management/sessions/{id}/result", session.remoteSessionId())
					.header(CAPABILITY_HEADER, session.capability())
					.body(Map.of())
					.retrieve()
					.body(ResultBody.class);
		} catch (RestClientException e) {
			String code = errorCode(e);
			if (RESULT_PENDING.equals(code)) {
				return PresentationResult.pending(false);
			}
			log.warn("event=vc_result_failed code={}", code);
			return PresentationResult.refused(RefusalCodes.statusFor(code), code, false);
		}
		return toResult(requestId, session, body);
	}

	private PresentationResult toResult(String requestId, VcRequestStore.Request session, ResultBody body) {
		if (body == null || !requestId.equals(body.interactionId())) {
			return PresentationResult.refused(PresentationStatus.FAILED, "UNEXPECTED_RESPONSE", false);
		}
		if ("refused".equals(body.status()) && body.error() != null) {
			String code = RefusalCodes.safeCode(body.error().code());
			return PresentationResult.refused(RefusalCodes.statusFor(code), code, false);
		}
		if (!"verified".equals(body.status()) || body.claims() == null) {
			return PresentationResult.refused(PresentationStatus.FAILED, "UNEXPECTED_RESPONSE", false);
		}
		Map<String, Object> claims = body.claims();
		PresentationProfile profile = session.profile();
		if (!Boolean.TRUE.equals(claims.get("enrolled"))) {
			return PresentationResult.refused(PresentationStatus.INVALID, "ENROLMENT_REQUIRED", false);
		}
		// An omitted or null student_id is a holder who did not share it, which is a different refusal from a
		// malformed result. It is reported only after every trust check below passes for the claims that were sent,
		// so an untrusted or stale result can never be told apart by saying "missing".
		boolean idMissing = profile.disclosesStudentId() && claims.get("student_id") == null;
		if (profile.disclosesStudentId() && !idMissing && !(claims.get("student_id") instanceof String)) {
			return PresentationResult.refused(PresentationStatus.INVALID, "MISSING_DISCLOSURE", false);
		}
		if (!trust.institutionId().equals(claims.get("institution_id"))) {
			return PresentationResult.refused(PresentationStatus.INVALID, "INSTITUTION_NOT_ALLOWED", false);
		}
		Set<String> requested = Set.copyOf(profile.requestedClaims());
		Set<String> required = new HashSet<>(requested);
		Set<String> sent = new HashSet<>(claims.keySet());
		if (idMissing) {
			required.remove("student_id");
			sent.remove("student_id");
		}
		if (!sent.equals(required) || !trustedEvidence(session, body.evidence(), idMissing)) {
			return PresentationResult.refused(PresentationStatus.INVALID, "RESULT_INVALID", false);
		}
		Instant now = clock.instant();
		BigDecimal timestamp = BigDecimal.valueOf(now.getEpochSecond()).add(BigDecimal.valueOf(now.getNano(), 9));
		if (body.evidence().expiresAt() == null || body.evidence().expiresAt().compareTo(timestamp) <= 0) {
			return PresentationResult.refused(PresentationStatus.EXPIRED, "EVIDENCE_STALE", false);
		}
		if (idMissing) {
			return PresentationResult.refused(PresentationStatus.INVALID, StudentId.MISSING_CODE, false);
		}
		String studentId = profile.disclosesStudentId() ? (String) claims.get("student_id") : null;
		// Only the pinned issuer can reach account lookup. A second issuer must never share this namespace.
		return PresentationResult.valid(new VerifiedClaims(trust.institutionId(), studentId), false);
	}

	/**
	 * When the student ID was not shared, the proof covers the other claims and may or may not list the
	 * undisclosed one; anything outside the requested claims is still refused.
	 */
	private boolean trustedEvidence(VcRequestStore.Request session, EvidenceBody evidence, boolean idMissing) {
		List<List<String>> paths = session.profile().requestedClaims().stream()
				.map(claim -> List.of("credentialSubject", claim)).toList();
		List<List<String>> mustCover = idMissing
				? paths.stream().filter(path -> !path.contains("student_id")).toList() : paths;
		// Older Redis entries cannot prove freshness without their original start time.
		return evidence != null && session.startedAt() != null
				&& trust.issuerDid().equals(evidence.issuerDid())
				&& trust.verifierDid().equals(evidence.verifierDid())
				&& trust.issuerKeyThumbprint().equals(evidence.issuerKeyThumbprint())
				&& trust.verifierKeyThumbprint().equals(evidence.verifierKeyThumbprint())
				&& CredWorksTrust.thumbprint(evidence.holderKeyThumbprint())
				&& "UniversityEducationCredential".equals(evidence.credentialType())
				&& "urn:credworks:education".equals(evidence.definitionId())
				&& "1".equals(evidence.definitionVersion())
				&& session.profile().credWorksName().equals(evidence.profile())
				&& evidence.claimPaths() != null && evidence.claimPaths().containsAll(mustCover)
				&& paths.containsAll(evidence.claimPaths())
				&& evidence.claimPaths().size() >= mustCover.size() && evidence.claimPaths().size() <= paths.size()
				&& (idMissing || evidence.claimPaths().size() == paths.size())
				&& evidence.verifiedAt() != null
				&& evidence.verifiedAt() >= session.startedAt().getEpochSecond()
				&& evidence.verifiedAt() <= clock.instant().getEpochSecond()
				&& evidence.verifiedAt() <= session.expiresAt().getEpochSecond();
	}

	/** The stable code from a CredWorks error body, or RUNTIME_UNAVAILABLE when there is none. */
	private static String errorCode(RestClientException e) {
		if (e instanceof RestClientResponseException response) {
			try {
				ErrorBody error = response.getResponseBodyAs(ErrorBody.class);
				if (error != null && error.error() != null && error.error().code() != null) {
					return RefusalCodes.safeCode(error.error().code());
				}
			} catch (RuntimeException unreadable) {
				// Fall through: an unreadable error body is treated as an outage.
			}
		}
		return "RUNTIME_UNAVAILABLE";
	}

	private record CreateSessionBody(
			String profile,
			@JsonProperty("interaction_id") String interactionId,
			String purpose) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	private record CreatedSession(
			@JsonProperty("session_id") String sessionId,
			@JsonProperty("interaction_id") String interactionId,
			@JsonProperty("correlation_capability") String capability,
			@JsonProperty("activation_uri") URI activationUri,
			@JsonProperty("expires_at") long expiresAt) {

		boolean isComplete() {
			return sessionId != null && capability != null && activationUri != null && expiresAt > 0;
		}
	}

	/** Evidence is validated in memory and never persisted or logged. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	private record ResultBody(
			String status,
			@JsonProperty("interaction_id") String interactionId,
			Map<String, Object> claims,
			EvidenceBody evidence,
			Code error) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	private record EvidenceBody(
			@JsonProperty("issuer_did") String issuerDid,
			@JsonProperty("verifier_did") String verifierDid,
			@JsonProperty("credential_type") String credentialType,
			@JsonProperty("definition_id") String definitionId,
			@JsonProperty("definition_version") String definitionVersion,
			String profile,
			@JsonProperty("claim_paths") List<List<String>> claimPaths,
			@JsonProperty("issuer_public_jwk_sha256_thumbprint") String issuerKeyThumbprint,
			@JsonProperty("verifier_public_jwk_sha256_thumbprint") String verifierKeyThumbprint,
			@JsonProperty("holder_public_jwk_sha256_thumbprint") String holderKeyThumbprint,
			@JsonProperty("verified_at") Long verifiedAt,
			@JsonProperty("expires_at") BigDecimal expiresAt) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	private record ErrorBody(Code error) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	private record Code(String code) {}
}
