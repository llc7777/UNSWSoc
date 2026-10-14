package com.unswsoc.backend.dto;

import com.unswsoc.backend.vc.PresentationRequest;
import java.net.URI;
import java.time.Instant;
import java.util.List;

/** walletUri is rendered as the QR code; requestedClaims is listed beside it (H18CBANANA-35). */
public record SignInStartResponse(
		String requestId, URI walletUri, Instant expiresAt, List<String> requestedClaims, boolean simulated) {

	public static SignInStartResponse from(PresentationRequest request) {
		return new SignInStartResponse(request.requestId(), request.walletUri(), request.expiresAt(),
				request.profile().requestedClaims(), request.simulated());
	}
}
