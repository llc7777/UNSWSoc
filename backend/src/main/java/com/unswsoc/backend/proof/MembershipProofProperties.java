package com.unswsoc.backend.proof;

import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Separate operator-approved generic credential scope, independent of Education sign-in. */
@ConfigurationProperties("unswsoc.membership-proof")
public record MembershipProofProperties(@DefaultValue("disabled") String mode,
        String managementUrl, String managementToken, String configurationId, String profile,
        String definitionId, String definitionVersion, String credentialType,
        String issuerDid, String verifierDid, String issuerKeyThumbprint, String verifierKeyThumbprint) {

    public boolean simulated() {
        return "simulated".equals(mode);
    }

    public boolean configured() {
        if (simulated()) {
            return true;
        }
        return "credworks".equals(mode) && secureManagementUrl() && List.of(value(managementUrl), value(managementToken),
                value(configurationId), value(profile), value(definitionId), value(definitionVersion),
                value(credentialType), value(issuerDid), value(verifierDid)).stream().noneMatch(String::isBlank)
                && configurationId.matches("[A-Za-z0-9_-]{1,64}") && profile.matches("[A-Za-z0-9_-]{1,64}")
                && !"UniversityEducationCredential".equals(credentialType)
                && thumbprint(issuerKeyThumbprint) && thumbprint(verifierKeyThumbprint);
    }

    private boolean secureManagementUrl() {
        try {
            URI uri = URI.create(value(managementUrl));
            return uri.getHost() != null && uri.getUserInfo() == null && uri.getQuery() == null
                    && uri.getFragment() == null && ("https".equals(uri.getScheme())
                    || "http".equals(uri.getScheme()) && List.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost()));
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    public String fingerprint() {
        try {
            String values = String.join("\n", value(mode), value(managementUrl), value(managementToken),
                    value(configurationId), value(profile), value(definitionId), value(definitionVersion),
                    value(credentialType), value(issuerDid), value(verifierDid), value(issuerKeyThumbprint),
                    value(verifierKeyThumbprint));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(values.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static boolean thumbprint(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{43}");
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    @Override
    public String toString() {
        return "MembershipProofProperties[mode=" + mode + "]";
    }
}
