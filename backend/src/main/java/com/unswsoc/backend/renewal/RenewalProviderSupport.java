package com.unswsoc.backend.renewal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;

final class RenewalProviderSupport {
    private RenewalProviderSupport() { }

    static void validate(MembershipRenewalProvider.Dispatch dispatch, String fingerprint) {
        if (dispatch == null || dispatch.operationId() == null || dispatch.credentialMembershipId() == null
                || dispatch.societyId() == null || !Objects.equals(fingerprint, dispatch.configurationFingerprint())
                || !opaque(dispatch.idempotencyKey(), 43) || !opaque(dispatch.predecessorIssuanceId(), 22)
                || dispatch.validFrom() == null || dispatch.validUntil() == null || dispatch.offerExpiresAt() == null
                || dispatch.validFrom().getNano() != 0 || dispatch.validUntil().getNano() != 0
                || dispatch.offerExpiresAt().getNano() != 0 || !dispatch.validUntil().isAfter(dispatch.validFrom())
                || Duration.between(dispatch.validFrom(), dispatch.validUntil()).getSeconds() > 31_536_000
                || !dispatch.offerExpiresAt().isAfter(dispatch.validFrom())
                || dispatch.offerExpiresAt().isAfter(dispatch.validUntil())) {
            throw new MembershipRenewalProvider.UnavailableException("RENEWAL_INPUT_INVALID", false);
        }
    }

    static Map<String, Object> body(MembershipRenewalProperties properties, MembershipRenewalProvider.Dispatch dispatch) {
        return Map.of("version", 1, "predecessor_issuance_id", dispatch.predecessorIssuanceId(),
                "configuration_id", properties.configurationId(), "claims", Map.of(
                        "membership_id", dispatch.credentialMembershipId().toString(),
                        "society_id", dispatch.societyId().toString(), "member", true),
                "valid_from", dispatch.validFrom().getEpochSecond(), "valid_until", dispatch.validUntil().getEpochSecond(),
                "offer_expires_at", dispatch.offerExpiresAt().getEpochSecond());
    }

    static boolean opaque(Object value, int length) {
        return value instanceof String string && string.matches("[A-Za-z0-9_-]{" + length + "}");
    }

    static String sha256Url(String value) {
        try {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
