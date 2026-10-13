package com.unswsoc.backend.vc;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Talks to a CredWorks partner runtime's management API (see credworks.xyz/developers/api).
 * The RestClient must already carry the management base URL and bearer token. Session IDs and
 * correlation capabilities stay in this class; callers only ever see our own request ID.
 */
public class CredWorksVcPlatformClient implements VcPlatformClient {

	private static final Logger log = LoggerFactory.getLogger(CredWorksVcPlatformClient.class);
	private static final String CAPABILITY_HEADER = "X-Session-Capability";
	private static final String RESULT_PENDING = "RESULT_PENDING";

	/** How long past expiry an unfinished session is kept before it is dropped. */
	private static final Duration RETENTION = Duration.ofMinutes(10);

	private final RestClient http;
	private final Clock clock;
	private final Map<String, Session> sessions = new ConcurrentHashMap<>();

	public CredWorksVcPlatformClient(RestClient http, Clock clock) {
		this.http = http;
		this.clock = clock;
	}

	@Override
	public PresentationRequest startPresentation(PresentationProfile profile, String purpose) {
		Instant now = clock.instant();
		sessions.values().removeIf(session -> now.isAfter(session.expiresAt().plus(RETENTION)));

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
		sessions.put(requestId, new Session(created.sessionId(), created.capability(), profile, expiresAt));
		return new PresentationRequest(requestId, profile, created.activationUri(), expiresAt, false);
	}

	@Override
	public PresentationResult fetchResult(String requestId) {
		Session session = sessions.get(requestId);
		if (session == null) {
			return PresentationResult.refused(PresentationStatus.INVALID, "REQUEST_NOT_FOUND", false);
		}
		PresentationResult result = consumeResult(requestId, session);
		if (result.status().isFinal()) {
			sessions.remove(requestId);
		}
		return result;
	}

	/** CredWorks answers RESULT_PENDING until the wallet responds, so one call covers polling too. */
	private PresentationResult consumeResult(String requestId, Session session) {
		ResultBody body;
		try {
			body = http.post()
					.uri("/management/sessions/{id}/result", session.sessionId())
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
		return toResult(requestId, session.profile(), body);
	}

	private static PresentationResult toResult(String requestId, PresentationProfile profile, ResultBody body) {
		if (body == null || !requestId.equals(body.interactionId())) {
			return PresentationResult.refused(PresentationStatus.FAILED, "UNEXPECTED_RESPONSE", false);
		}
		if ("refused".equals(body.status()) && body.error() != null) {
			String code = body.error().code();
			return PresentationResult.refused(RefusalCodes.statusFor(code), code, false);
		}
		if (!"verified".equals(body.status()) || body.claims() == null || body.claims().institutionId() == null) {
			return PresentationResult.refused(PresentationStatus.FAILED, "UNEXPECTED_RESPONSE", false);
		}
		ClaimsBody claims = body.claims();
		if (!Boolean.TRUE.equals(claims.enrolled())) {
			return PresentationResult.refused(PresentationStatus.INVALID, "ENROLMENT_REQUIRED", false);
		}
		if (profile.disclosesStudentId() && claims.studentId() == null) {
			return PresentationResult.refused(PresentationStatus.INVALID, "MISSING_DISCLOSURE", false);
		}
		String studentId = profile.disclosesStudentId() ? claims.studentId() : null;
		return PresentationResult.valid(new VerifiedClaims(claims.institutionId(), studentId), false);
	}

	/** The stable code from a CredWorks error body, or RUNTIME_UNAVAILABLE when there is none. */
	private static String errorCode(RestClientException e) {
		if (e instanceof RestClientResponseException response) {
			try {
				ErrorBody error = response.getResponseBodyAs(ErrorBody.class);
				if (error != null && error.error() != null && error.error().code() != null) {
					return error.error().code();
				}
			} catch (RuntimeException unreadable) {
				// Fall through: an unreadable error body is treated as an outage.
			}
		}
		return "RUNTIME_UNAVAILABLE";
	}

	private record Session(String sessionId, String capability, PresentationProfile profile, Instant expiresAt) {}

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

	/** evidence is ignored: the portal keeps no credential payloads (H18CBANANA-2). */
	@JsonIgnoreProperties(ignoreUnknown = true)
	private record ResultBody(
			String status,
			@JsonProperty("interaction_id") String interactionId,
			ClaimsBody claims,
			Code error) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	private record ClaimsBody(
			Boolean enrolled,
			@JsonProperty("institution_id") String institutionId,
			@JsonProperty("student_id") String studentId) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	private record ErrorBody(Code error) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	private record Code(String code) {}
}
