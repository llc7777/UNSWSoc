package com.unswsoc.backend.renewal;

public final class DisabledMembershipRenewalProvider implements MembershipRenewalProvider {
    private final String fingerprint;

    public DisabledMembershipRenewalProvider(MembershipRenewalProperties properties) {
        fingerprint = properties.fingerprint();
    }

    @Override
    public boolean simulated() {
        return false;
    }

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public String configurationFingerprint() {
        return fingerprint;
    }

    @Override
    public Handoff create(Dispatch dispatch) {
        throw new UnavailableException("RENEWAL_NOT_CONFIGURED", false);
    }

    @Override
    public Receipt poll(Dispatch dispatch, String providerRenewalId) {
        throw new UnavailableException("RENEWAL_NOT_CONFIGURED", false);
    }
}
