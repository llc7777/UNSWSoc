package com.unswsoc.backend.renewal;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Issuer management is configured separately from Education and membership presentation verification. */
@ConfigurationProperties("unswsoc.membership-renewal")
public record MembershipRenewalProperties(@DefaultValue("disabled") String mode, String managementUrl,
        String managementToken, String issuerOrigin, String configurationId,
        @DefaultValue(MembershipRenewalProperties.PINNED_REVISION) String runtimeRevision) {
    public static final String PINNED_REVISION = "239edc2278835685da1c7bbae64a2cbd50885ed6";

    public boolean configured() {
        return "credworks".equals(mode) && origin(managementUrl, true) && origin(issuerOrigin, false)
                && managementToken != null && !managementToken.isBlank() && managementToken.length() <= 4096
                && managementToken.chars().noneMatch(character -> character <= 0x20 || character == 0x7f)
                && configurationId != null && configurationId.matches("[A-Za-z0-9_-]{1,64}")
                && PINNED_REVISION.equals(runtimeRevision);
    }

    public String fingerprint() {
        return digest(String.join("\n", List.of(value(mode), value(managementUrl), value(managementToken),
                value(issuerOrigin), value(configurationId), value(runtimeRevision))));
    }

    static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static String normalizedOrigin(String origin) {
        return origin.endsWith("/") ? origin.substring(0, origin.length() - 1) : origin;
    }

    private static boolean origin(String value, boolean privateManagement) {
        try {
            URI uri = URI.create(value == null ? "" : value);
            return uri.getHost() != null && uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null
                    && (uri.getRawPath().isEmpty() || "/".equals(uri.getRawPath()))
                    && ("https".equals(uri.getScheme()) || privateManagement && "http".equals(uri.getScheme())
                    && List.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost()));
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    @Override
    public String toString() {
        return "MembershipRenewalProperties[mode=" + mode + "]";
    }
}
