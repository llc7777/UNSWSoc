package com.unswsoc.backend.vc;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/** One accepted identity authority. Changing it requires an explicit account migration. */
@ConfigurationProperties("unswsoc.vc.credworks.trust")
public record CredWorksTrust(String institutionId, String issuerDid, String verifierDid,
		String issuerKeyThumbprint, String verifierKeyThumbprint) {

	void requireConfigured() {
		if (!StringUtils.hasText(institutionId) || !StringUtils.hasText(issuerDid)
				|| !StringUtils.hasText(verifierDid) || !thumbprint(issuerKeyThumbprint)
				|| !thumbprint(verifierKeyThumbprint)) {
			throw new IllegalStateException("CredWorks requires an explicit institution, issuer, verifier and key thumbprints");
		}
	}

	static boolean thumbprint(String value) {
		return value != null && value.matches("[A-Za-z0-9_-]{43}");
	}
}
