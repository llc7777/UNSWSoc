package com.unswsoc.backend.vc;

import java.io.Serializable;
import java.net.URI;
import java.time.Instant;

/**
 * A started presentation request. walletUri is the handoff the frontend renders as a QR code or
 * link. simulated is true when the request came from test mode, so it can be labelled as such.
 */
public record PresentationRequest(
		String requestId,
		PresentationProfile profile,
		URI walletUri,
		Instant expiresAt,
		boolean simulated) implements Serializable {}
