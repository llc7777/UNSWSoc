package com.unswsoc.backend.proof;

import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.service.CredentialCheckLog;
import com.unswsoc.backend.config.AccessPolicy;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipProofSnapshot;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.client.RestClient;

/**
 * The credential failure cases of H18CBANANA-36 for the membership proof, which is the credential check that
 * society check-in and voting will build on. Sign-in has its own end-to-end coverage (SignInRefusalTest,
 * RefusalCodesTest, CredWorksVcPlatformClientTest). Each parameterised name below reads as one row of the test report.
 * Whatever the failure, the outcome must be a refusal or unavailable, and never VERIFIED.
 */
class MembershipProofCredentialFailureTest {
    private static final Instant NOW = CredWorksMembershipProofClientTest.NOW;
    private static final String REQUEST = CredWorksMembershipProofClientTest.REQUEST;
    private static final UUID MEMBER = CredWorksMembershipProofClientTest.MEMBER;
    private static final UUID SOCIETY = CredWorksMembershipProofClientTest.SOCIETY;
    private static final MembershipProofProperties REAL = CredWorksMembershipProofClientTest.CONFIG;
    private static final MembershipProofProperties SIMULATED = new MembershipProofProperties("simulated",
            "https://verifier.test", "private-token", "society-membership", "membership_proof", "urn:test:membership",
            "1", "SocietyMembershipCredential", "did:web:issuer.test", "did:web:verifier.test", "i".repeat(43),
            "v".repeat(43));

    private final RedisMembershipProofStore store = mock(RedisMembershipProofStore.class);
    private final CredWorksMembershipProofClient provider = mock(CredWorksMembershipProofClient.class);
    private final MembershipRepository members = mock(MembershipRepository.class);
    private final RoleAssignmentRepository roles = mock(RoleAssignmentRepository.class);
    private final CredentialCheckLog checkLog = mock(CredentialCheckLog.class);
    private final SocietyRepository societies = mock(SocietyRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final UUID owner = UUID.randomUUID();
    private final CredWorksMembershipProofClient client = new CredWorksMembershipProofClient(REAL,
            RestClient.create(), Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void currentExecutiveOfAnApprovedSociety() {
        Society society = mock(Society.class);
        when(society.getId()).thenReturn(SOCIETY);
        when(society.getStatus()).thenReturn(SocietyStatus.APPROVED);
        when(roles.existsByUserIdAndRoleNameAndSocietyId(owner, RoleName.EXECUTIVE, SOCIETY)).thenReturn(true);
        when(users.findById(owner)).thenReturn(Optional.of(new User("Executive", "exec@test.invalid", UserStatus.ACTIVE)));
        when(societies.findById(SOCIETY)).thenReturn(Optional.of(society));
    }

    private MembershipProofService service(MembershipProofProperties config) {
        return new MembershipProofService(config, store, provider, members, new AccessPolicy(roles), societies, users,
                checkLog, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void providerRestartEndsTheRequestWithoutRecordingACredentialRefusal() {
        var claim = CredWorksMembershipProofClientTest.claim();
        when(store.claim(any(), any(), any(), any(), any())).thenReturn(claim);
        when(store.release(any(), any(), any(), any(), any(), anyBoolean())).thenReturn(true);
        when(provider.result(REQUEST, claim)).thenReturn(new CredWorksMembershipProofClient.Decision(
                MembershipProofResult.Status.EXPIRED, "PROVIDER_SESSION_LOST", null, null));
        var result = service(REAL).result(owner, SOCIETY, REQUEST);
        assertThat(result.status()).isEqualTo(MembershipProofResult.Status.EXPIRED);
        assertThat(result.reasonCode()).isEqualTo("PROVIDER_SESSION_LOST");
        verify(store).release(eq(owner), eq(SOCIETY), eq(REQUEST), eq(claim.fence()), any(), eq(true));
        verifyNoInteractions(members, checkLog);
    }

    private RedisMembershipProofStore.Claim simulatedClaim(String outcome, UUID membership) {
        var claim = new RedisMembershipProofStore.Claim("CLAIMED", "fence", NOW.minusSeconds(1), NOW.plusSeconds(120),
                "", "", outcome, membership.toString());
        when(store.claim(eq(owner), eq(SOCIETY), eq(REQUEST), any(), any())).thenReturn(claim);
        when(store.release(eq(owner), eq(SOCIETY), eq(REQUEST), eq("fence"), any(), anyBoolean())).thenReturn(true);
        return claim;
    }

    private MembershipProofSnapshot activeMembershipIn(UUID society) {
        return new MembershipProofSnapshot(society, MembershipStatus.ACTIVE, NOW.minusSeconds(30), NOW.plusSeconds(600),
                UserStatus.ACTIVE, SocietyStatus.APPROVED, UserStatus.ACTIVE, owner);
    }

    // ---- The membership check as the executive sees it, one row per failure -------------------------------

    @Test
    @DisplayName("control: a valid presentation for a current membership is verified")
    void aValidPresentationIsVerified() {
        simulatedClaim("VALID", MEMBER);
        when(members.findProofSnapshot(MEMBER, owner, RoleName.EXECUTIVE)).thenReturn(Optional.of(activeMembershipIn(SOCIETY)));

        assertThat(service(SIMULATED).result(owner, SOCIETY, REQUEST).status())
                .isEqualTo(MembershipProofResult.Status.VERIFIED);
        verify(checkLog).record(CredentialCheckAction.MEMBERSHIP_ELIGIBILITY, CredentialCheckResult.PASSED,
                CredentialCheckLog.VERIFIED, owner, SOCIETY, null);
    }

    @ParameterizedTest(name = "{0} presentation: {1} with reason {2}")
    @CsvSource({
        "EXPIRED,             REFUSED,     FRESHNESS_CHECK_FAILED",
        "REVOKED,             REFUSED,     STATUS_CHECK_FAILED",
        "WRONG_SOCIETY,       REFUSED,     SOCIETY_MISMATCH",
        "INVALID,             REFUSED,     RESULT_INVALID",
        "SERVICE_UNAVAILABLE, UNAVAILABLE, PROVIDER_UNAVAILABLE",
    })
    void eachSimulatedFailureIsRefusedWithItsOwnReason(MembershipProofService.Outcome outcome,
            MembershipProofResult.Status status, String reason) {
        simulatedClaim(outcome.name(), MEMBER);

        var result = service(SIMULATED).result(owner, SOCIETY, REQUEST);

        assertThat(result.status()).isEqualTo(status);
        assertThat(result.reasonCode()).isEqualTo(reason);
        verifyNoInteractions(members);
        // A refusal is logged once with its reason. An unreachable provider is not a verdict, so it is not logged.
        if (status == MembershipProofResult.Status.REFUSED) {
            verify(checkLog).record(CredentialCheckAction.MEMBERSHIP_ELIGIBILITY, CredentialCheckResult.REFUSED,
                    reason, owner, SOCIETY, null);
        } else {
            verifyNoInteractions(checkLog);
        }
    }

    // ---- What the verifier can tell us ----------------------------------------------------------------------

    @ParameterizedTest(name = "verifier refusal {0} ({1}) is refused as {2}")
    @CsvSource({
        "FRESHNESS_CHECK_FAILED, expired,                FRESHNESS_CHECK_FAILED",
        "STATUS_CHECK_FAILED,    revoked,                STATUS_CHECK_FAILED",
        "ISSUER_NOT_AUTHORIZED,  untrusted issuer,       PROVIDER_REFUSED",
        "INVALID_SIGNATURE,      tampered,               PROVIDER_REFUSED",
        "BINDING_CHECK_FAILED,   wrong holder binding,   PROVIDER_REFUSED",
        "RESULT_CONSUMED,        replayed,               PROVIDER_REFUSED",
        "SESSION_EXPIRED,        timed out,              PROVIDER_REFUSED",
        "something-unlisted,     unknown refusal,        PROVIDER_REFUSED",
    })
    void eachVerifierRefusalIsRefusedAndNeverVerified(String code, String meaning, String reason) {
        var refusal = Map.of("status", "refused", "interaction_id", REQUEST, "error", Map.of("code", code));

        var decision = client.validate(REQUEST, CredWorksMembershipProofClientTest.claim(), NOW, refusal);

        assertThat(decision.status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        assertThat(decision.reason()).isEqualTo(reason);
    }

    @Test
    @DisplayName("replayed: a result for a different request is never accepted")
    void aResultForAnotherRequestIsRefused() {
        var body = CredWorksMembershipProofClientTest.body();
        body.put("interaction_id", UUID.randomUUID().toString());

        var decision = client.validate(REQUEST, CredWorksMembershipProofClientTest.claim(), NOW, body);

        assertThat(decision.status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        assertThat(decision.reason()).isEqualTo("RESULT_INVALID");
    }

    @Test
    @DisplayName("tampered: a result with no body is refused")
    void anEmptyResultIsRefused() {
        var decision = client.validate(REQUEST, CredWorksMembershipProofClientTest.claim(), NOW, null);

        assertThat(decision.status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        assertThat(decision.reason()).isEqualTo("RESULT_INVALID");
    }

    @ParameterizedTest(name = "tampered claim {0} is refused")
    @CsvSource({"membership_id", "society_id"})
    void aClaimThatIsNotACanonicalIdentifierIsRefused(String claim) {
        var body = CredWorksMembershipProofClientTest.body();
        CredWorksMembershipProofClientTest.claims(body).put(claim, UUID.randomUUID().toString().toUpperCase());

        var decision = client.validate(REQUEST, CredWorksMembershipProofClientTest.claim(), NOW, body);

        assertThat(decision.status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        assertThat(decision.reason()).isEqualTo("RESULT_INVALID");
    }

    @Test
    @DisplayName("untrusted issuer: evidence from an issuer we do not pin is refused")
    void evidenceFromAnotherIssuerIsRefused() {
        var body = CredWorksMembershipProofClientTest.body();
        CredWorksMembershipProofClientTest.evidence(body).put("issuer_did", "did:web:someone-else.test");

        var decision = client.validate(REQUEST, CredWorksMembershipProofClientTest.claim(), NOW, body);

        assertThat(decision.status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        assertThat(decision.reason()).isEqualTo("RESULT_INVALID");
    }

    // ---- Wrong society -------------------------------------------------------------------------------------

    @Test
    @DisplayName("wrong society: the verifier says the credential is for another society")
    void aCredentialForAnotherSocietyIsRefused() {
        var claim = CredWorksMembershipProofClientTest.claim();
        when(store.claim(eq(owner), eq(SOCIETY), eq(REQUEST), any(), any())).thenReturn(claim);
        when(store.release(eq(owner), eq(SOCIETY), eq(REQUEST), eq(claim.fence()), any(), anyBoolean())).thenReturn(true);
        when(provider.result(REQUEST, claim)).thenReturn(new CredWorksMembershipProofClient.Decision(
                MembershipProofResult.Status.VERIFIED, null, MEMBER, UUID.randomUUID(),
                BigDecimal.valueOf(NOW.plusSeconds(60).getEpochSecond())));

        var result = service(REAL).result(owner, SOCIETY, REQUEST);

        assertThat(result.status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        assertThat(result.reasonCode()).isEqualTo("SOCIETY_MISMATCH");
        verifyNoInteractions(members);
    }

    @ParameterizedTest(name = "wrong society: {0}")
    @CsvSource({
        "the membership belongs to another society, false",
        "the membership does not exist,             true",
    })
    void aMembershipThatIsNotInThisSocietyIsRefused(String situation, boolean missing) {
        var claim = CredWorksMembershipProofClientTest.claim();
        when(store.claim(eq(owner), eq(SOCIETY), eq(REQUEST), any(), any())).thenReturn(claim);
        when(store.release(eq(owner), eq(SOCIETY), eq(REQUEST), eq(claim.fence()), any(), anyBoolean())).thenReturn(true);
        when(provider.result(REQUEST, claim)).thenReturn(new CredWorksMembershipProofClient.Decision(
                MembershipProofResult.Status.VERIFIED, null, MEMBER, SOCIETY,
                BigDecimal.valueOf(NOW.plusSeconds(60).getEpochSecond())));
        when(members.findProofSnapshot(MEMBER, owner, RoleName.EXECUTIVE)).thenReturn(missing
                ? Optional.empty() : Optional.of(activeMembershipIn(UUID.randomUUID())));

        var result = service(REAL).result(owner, SOCIETY, REQUEST);

        assertThat(result.status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        assertThat(result.reasonCode()).isEqualTo("SOCIETY_MISMATCH");
    }

    // ---- Timed out and replayed requests -----------------------------------------------------------------

    @Test
    @DisplayName("timed out: a request that ran out of time is expired and the verifier is never asked")
    void anExpiredRequestIsExpiredWithoutAskingTheVerifier() {
        when(store.claim(eq(owner), eq(SOCIETY), eq(REQUEST), any(), any())).thenReturn(
                new RedisMembershipProofStore.Claim("EXPIRED", null, null, null, null, null, null, null));

        var result = service(REAL).result(owner, SOCIETY, REQUEST);

        assertThat(result.status()).isEqualTo(MembershipProofResult.Status.EXPIRED);
        assertThat(result.reasonCode()).isEqualTo("SESSION_EXPIRED");
        verifyNoInteractions(provider, members);
    }

    @Test
    @DisplayName("replayed: a request that is no longer claimable is never verified and the verifier is never asked")
    void aRequestThatIsAlreadyConsumedOrUnknownIsNotVerified() {
        when(store.claim(eq(owner), eq(SOCIETY), eq(REQUEST), any(), any())).thenReturn(
                new RedisMembershipProofStore.Claim("MISSING", null, null, null, null, null, null, null));

        var result = service(REAL).result(owner, SOCIETY, REQUEST);

        assertThat(result.status()).isEqualTo(MembershipProofResult.Status.UNAVAILABLE);
        verifyNoInteractions(provider, members);
    }
}
