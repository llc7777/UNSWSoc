package com.unswsoc.backend.config;

import java.io.Serializable;
import java.util.UUID;

/** Internal session grant from the same verified presentation that authenticated the account. */
public record AuthenticatedWallet(UUID userId, String thumbprint, boolean simulated) implements Serializable {
	public static final String SESSION_ATTRIBUTE = AuthenticatedWallet.class.getName();

	@Override
	public String toString() {
		return "AuthenticatedWallet[redacted]";
	}
}
