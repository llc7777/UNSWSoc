package com.unswsoc.backend.checkin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.service.CredentialCheckLog;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.proof.CredWorksMembershipProofClient;
import com.unswsoc.backend.proof.MembershipProofProperties;
import com.unswsoc.backend.proof.MembershipProofResult;
import com.unswsoc.backend.proof.MembershipProofService;
import com.unswsoc.backend.proof.RedisMembershipProofStore;
import com.unswsoc.backend.repository.AttendanceRecordRepository;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.net.URI;
import java.net.HttpCookie;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.session.SessionRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Committed PostgreSQL writes, real Redis sessions, and the browser's actual CSRF cookie. */
@SpringBootTest(properties = {"app.seed.enabled=false", "unswsoc.vc.mode=simulated",
        "unswsoc.membership-proof.mode=simulated", "unswsoc.membership-expiry.enabled=false"})
@AutoConfigureMockMvc
class EventCheckInIntegrationTests {
    private static final String NAMESPACE = "unswsoc:test:checkin:" + UUID.randomUUID();

    @DynamicPropertySource
    static void isolatedRedisNamespace(DynamicPropertyRegistry registry) {
        registry.add("unswsoc.vc.redis-namespace", () -> NAMESPACE);
    }

    @Autowired private MockMvc mvc;
    @Autowired private SessionRepository<?> sessions;
    @Autowired private SimulatedVcPlatformClient wallet;
    @Autowired private UserRepository users;
    @Autowired private SocietyRepository societies;
    @Autowired private RoleRepository roles;
    @Autowired private RoleAssignmentRepository assignments;
    @Autowired private MembershipRepository memberships;
    @Autowired private EventRepository events;
    @Autowired private AttendanceRecordRepository attendance;
    @Autowired private CredentialVerificationResultRepository verifications;
    @Autowired private EventCheckInAdmission admission;
    @Autowired private RedisEventCheckInStore store;
    @Autowired private MembershipProofProperties config;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;

    private final List<UUID> userIds = new ArrayList<>();
    private final List<UUID> societyIds = new ArrayList<>();
    private final List<UUID> eventIds = new ArrayList<>();
    private final List<Browser> browsers = new ArrayList<>();
    private Browser executive;
    private Society society;
    private Event event;
    private User holder;
    private Membership membership;

    @BeforeEach
    void committedFixtures() throws Exception {
        society = society();
        executive = executive(society);
        holder = user("Attendee Name");
        membership = membership(holder, society);
        event = event(society, EventStatus.PUBLISHED, Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600));
    }

    @Test
    void admissionCommitsOnlyTheMinimalOutcomeAndShowsTheAttendanceList() throws Exception {
        executive.perform(get(checkInEventsUrl())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventId").value(event.getId().toString()))
                .andExpect(jsonPath("$[0].running").value(true));
        String request = start(executive);
        executive.post(resultUrl(request)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));

        String response = simulate(executive, request, membership.getId(), "VALID")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ADMITTED"))
                .andExpect(jsonPath("$.attendeeName").value("Attendee Name"))
                .andReturn().getResponse().getContentAsString();
        String checkedIn = JsonPath.read(response, "$.checkedInAt");
        assertOneMinimalAdmission();
        executive.perform(get(attendanceUrl())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].displayName").value("Attendee Name"))
                .andExpect(jsonPath("$[0].checkedInAt").value(checkedIn))
                .andExpect(jsonPath("$[0].studentId").doesNotExist())
                .andExpect(jsonPath("$[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].membershipId").doesNotExist());
    }

    @Test
    void replayAndAnotherPresentationKeepTheOriginalTimeWithoutAnotherVerification() throws Exception {
        String firstRequest = start(executive);
        String first = simulate(executive, firstRequest, membership.getId(), "VALID")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ADMITTED"))
                .andReturn().getResponse().getContentAsString();
        String checkedIn = JsonPath.read(first, "$.checkedInAt");
        executive.post(resultUrl(firstRequest)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ADMITTED"))
                .andExpect(jsonPath("$.checkedInAt").value(checkedIn));

        String secondRequest = start(executive);
        assertThat(secondRequest).isNotEqualTo(firstRequest);
        simulate(executive, secondRequest, membership.getId(), "VALID").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ALREADY_CHECKED_IN"))
                .andExpect(jsonPath("$.checkedInAt").value(checkedIn));
        assertOneMinimalAdmission();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void renewalRetiresPreviousProofReferencesAndTheNewReferenceChecksInOnlyOnce(boolean alreadyRenewed) {
        UUID retired = alreadyRenewed ? activateReplacementReference() : membership.getId();
        UUID current = activateReplacementReference();
        var presented = new AtomicReference<>(retired);
        var provider = mock(CredWorksMembershipProofClient.class);
        Clock clock = Clock.systemUTC();
        when(provider.start(any(), any(), any())).thenAnswer(ignored -> new CredWorksMembershipProofClient.Created(
                "test-renewal-session", "test-capability", URI.create("urn:test:renewed-proof"), clock.instant().plusSeconds(120)));
        when(provider.result(any(), any())).thenAnswer(ignored -> {
            Instant deadline = clock.instant().plusSeconds(60);
            return new CredWorksMembershipProofClient.Decision(MembershipProofResult.Status.VERIFIED, null,
                    presented.get(), society.getId(), BigDecimal.valueOf(deadline.getEpochSecond())
                            .add(BigDecimal.valueOf(deadline.getNano(), 9)));
        });
        EventCheckInService service = service(remoteConfig(), clock, provider);
        UUID owner = executive.user.getId();
        String oldRequest = service.start(owner, society.getId(), event.getId()).requestId();

        assertThat(service.result(owner, society.getId(), event.getId(), oldRequest).status())
                .isEqualTo(EventCheckInResult.Status.REFUSED);
        assertNoAdmission();

        presented.set(current);
        String currentRequest = service.start(owner, society.getId(), event.getId()).requestId();
        EventCheckInResult admitted = service.result(owner, society.getId(), event.getId(), currentRequest);
        assertThat(admitted.status()).isEqualTo(EventCheckInResult.Status.ADMITTED);
        assertOneMinimalAdmission();

        String duplicateRequest = service.start(owner, society.getId(), event.getId()).requestId();
        EventCheckInResult duplicate = service.result(owner, society.getId(), event.getId(), duplicateRequest);
        assertThat(duplicate.status()).isEqualTo(EventCheckInResult.Status.ALREADY_CHECKED_IN);
        assertThat(duplicate.checkedInAt()).isEqualTo(admitted.checkedInAt());
        assertOneMinimalAdmission();
    }

    @Test
    void simulatedWalletUsesTheRenewedReferenceForTheSelectedLocalMembership() throws Exception {
        UUID reference = activateReplacementReference();
        assertThat(reference).isNotEqualTo(membership.getId());
        String first = simulate(executive, start(executive), membership.getId(), "VALID")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ADMITTED"))
                .andReturn().getResponse().getContentAsString();
        simulate(executive, start(executive), membership.getId(), "VALID")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ALREADY_CHECKED_IN"))
                .andExpect(jsonPath("$.checkedInAt").value(JsonPath.<String>read(first, "$.checkedInAt")));
        assertOneMinimalAdmission();
    }

    private UUID activateReplacementReference() {
        UUID reference = UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            Membership current = memberships.findLockedById(membership.getId()).orElseThrow();
            current.activateRenewal(current.getExpiresAt().plusSeconds(31_536_000), reference,
                    "checkin-renewal-" + UUID.randomUUID(), Instant.now().truncatedTo(ChronoUnit.MICROS));
        });
        return reference;
    }

    @ParameterizedTest
    @ValueSource(strings = {"EXPIRED", "REVOKED", "WRONG_SOCIETY", "INVALID", "SERVICE_UNAVAILABLE"})
    void unsuccessfulCredentialEvidenceNeverCreatesAttendanceOrVerification(String outcome) throws Exception {
        simulate(executive, start(executive), membership.getId(), outcome).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SERVICE_UNAVAILABLE".equals(outcome) ? "UNAVAILABLE" : "REFUSED"))
                .andExpect(jsonPath("$.checkedInAt").doesNotExist());
        assertNoAdmission();
    }

    @ParameterizedTest
    @EnumSource(value = MembershipStatus.class, names = {"REVOKED", "EXPIRED"})
    void aValidPresentationCannotOverrideTheLocalMembershipStatus(MembershipStatus status) throws Exception {
        String request = start(executive);
        jdbc.update("UPDATE memberships SET status = ? WHERE id = ?", status.name(), membership.getId());
        simulate(executive, request, membership.getId(), "VALID").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSED"));
        assertNoAdmission();
    }

    @Test
    void aCredentialForAnotherSocietyDoesNotAdmitItsHolder() throws Exception {
        Membership other = membership(holder, society());
        simulate(executive, start(executive), other.getId(), "VALID").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSED"));
        assertNoAdmission();
    }

    @ParameterizedTest
    @ValueSource(strings = {"EXPIRES_NOW", "STARTS_LATER"})
    void activeMembershipMustBeWithinItsCurrentTerm(String state) {
        Instant now = Instant.now().plusSeconds(2).truncatedTo(ChronoUnit.MICROS);
        Instant starts = "STARTS_LATER".equals(state) ? now.plusSeconds(1) : now.minusSeconds(60);
        Instant expires = "EXPIRES_NOW".equals(state) ? now : now.plusSeconds(60);
        jdbc.update("UPDATE memberships SET joined_at = ?, expires_at = ? WHERE id = ?",
                Timestamp.from(starts), Timestamp.from(expires), membership.getId());
        EventCheckInService service = service(config, Clock.fixed(now, ZoneOffset.UTC), mock(CredWorksMembershipProofClient.class));
        UUID owner = executive.user.getId();
        String request = service.start(owner, society.getId(), event.getId()).requestId();
        EventCheckInResult result = service.simulate(owner, society.getId(), event.getId(), request, membership.getId(),
                MembershipProofService.Outcome.VALID);
        assertThat(result.status()).isEqualTo(EventCheckInResult.Status.REFUSED);
        assertThat(result.reasonCode()).isEqualTo("MEMBERSHIP_NOT_CURRENT");
        assertNoAdmission();
    }

    @Test
    void signedOutStudentAndAnotherSocietysExecutiveCannotUseTheCheckInEndpoints() throws Exception {
        Browser anonymous = browser();
        anonymous.perform(get("/auth/csrf")).andExpect(status().isNoContent());
        anonymous.perform(get(checkInEventsUrl())).andExpect(status().isUnauthorized());
        anonymous.post(startUrl()).andExpect(status().isUnauthorized());
        Browser student = signedIn();
        student.perform(get(checkInEventsUrl())).andExpect(status().isForbidden());
        student.post(startUrl()).andExpect(status().isForbidden());
        Browser other = executive(society());
        other.perform(get(attendanceUrl())).andExpect(status().isForbidden());
        other.post(startUrl()).andExpect(status().isForbidden());
        assertNoAdmission();
    }

    @Test
    void everyPostRequiresTheCurrentCsrfCookieAndHeader() throws Exception {
        executive.perform(post(startUrl())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        String request = start(executive);
        executive.perform(post(resultUrl(request))).andExpect(status().isForbidden());
        executive.perform(post(simulateUrl(request)).contentType(MediaType.APPLICATION_JSON)
                .content(simulation(membership.getId(), "VALID"))).andExpect(status().isForbidden());
        assertNoAdmission();
    }

    @Test
    void anotherExecutiveCannotPollOrAnswerTheInitiatorsRequest() throws Exception {
        String request = start(executive);
        Browser other = executive(society);
        other.post(resultUrl(request)).andExpect(status().isNotFound());
        simulate(other, request, membership.getId(), "VALID").andExpect(status().isNotFound());
        simulate(executive, request, membership.getId(), "VALID").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ADMITTED"));
        assertOneMinimalAdmission();
    }

    @Test
    void theSameExecutiveCannotUseARequestForAnotherEventOrSociety() throws Exception {
        String request = start(executive);
        Event another = event(society, EventStatus.PUBLISHED, Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600));
        String differentEvent = eventsUrl() + "/" + another.getId() + "/check-ins/" + request;
        executive.post(differentEvent + "/result").andExpect(status().isNotFound());
        executive.post(differentEvent + "/simulate", simulation(membership.getId(), "VALID")).andExpect(status().isNotFound());
        Society other = society();
        assignments.save(new RoleAssignment(executive.user, roles.getReferenceById(RoleName.EXECUTIVE), other, "Secretary"));
        membership(executive.user, other);
        executive.post("/societies/" + other.getId() + "/events/" + event.getId() + "/check-ins/" + request + "/result")
                .andExpect(status().isNotFound());
        assertNoAdmission();
    }

    @ParameterizedTest
    @ValueSource(strings = {"MISSING", "REVOKED", "EXPIRED"})
    void executiveAuthorityRequiresACurrentMembershipAsWellAsTheRole(String state) throws Exception {
        if ("MISSING".equals(state)) {
            jdbc.update("DELETE FROM memberships WHERE user_id = ? AND society_id = ?", executive.user.getId(), society.getId());
        } else if ("REVOKED".equals(state)) {
            jdbc.update("UPDATE memberships SET status = 'REVOKED' WHERE user_id = ? AND society_id = ?",
                    executive.user.getId(), society.getId());
        } else {
            jdbc.update("UPDATE memberships SET expires_at = ? WHERE user_id = ? AND society_id = ?",
                    Timestamp.from(Instant.now().minusSeconds(1)), executive.user.getId(), society.getId());
        }
        executive.perform(get(checkInEventsUrl())).andExpect(status().isForbidden());
        executive.post(startUrl()).andExpect(status().isForbidden());
        assertNoAdmission();
    }

    @ParameterizedTest
    @EnumSource(value = EventStatus.class, names = {"DRAFT", "COMPLETED", "CANCELLED"})
    void anEventThatIsNotPublishedCannotStartCheckIn(EventStatus state) throws Exception {
        jdbc.update("UPDATE events SET status = ? WHERE id = ?", state.name(), event.getId());
        executive.post(startUrl()).andExpect(status().isConflict());
        assertNoAdmission();
    }

    @Test
    void checkInClosesAtTheExactEventEnd() {
        Instant end = Instant.now().plusSeconds(2).truncatedTo(ChronoUnit.MICROS);
        jdbc.update("UPDATE events SET ends_at = ? WHERE id = ?", Timestamp.from(end), event.getId());
        EventCheckInService service = service(config, Clock.fixed(end, ZoneOffset.UTC), mock(CredWorksMembershipProofClient.class));
        assertThatThrownBy(() -> service.start(executive.user.getId(), society.getId(), event.getId()))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .satisfies(failure -> assertThat(((org.springframework.web.server.ResponseStatusException) failure)
                        .getStatusCode().value()).isEqualTo(409));
        assertNoAdmission();
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNCHANGED", "MEMBERSHIP_REVOKED", "HOLDER_SUSPENDED", "EXECUTIVE_REMOVED", "EVENT_CANCELLED"})
    void providerSuccessIsRecheckedAgainstChangesCommittedDuringTheCall(String change) {
        MembershipProofProperties remote = remoteConfig();
        var provider = mock(CredWorksMembershipProofClient.class);
        Clock clock = Clock.systemUTC();
        when(provider.start(any(), any(), any())).thenAnswer(ignored -> new CredWorksMembershipProofClient.Created(
                "test-remote-session", "test-capability", URI.create("urn:test:remote-proof"), clock.instant().plusSeconds(120)));
        when(provider.result(any(), any())).thenAnswer(ignored -> {
            switch (change) {
                case "MEMBERSHIP_REVOKED" -> jdbc.update("UPDATE memberships SET status = 'REVOKED' WHERE id = ?", membership.getId());
                case "HOLDER_SUSPENDED" -> jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE id = ?", holder.getId());
                case "EXECUTIVE_REMOVED" -> jdbc.update("DELETE FROM role_assignments WHERE user_id = ? AND role_name = 'EXECUTIVE'",
                        executive.user.getId());
                case "EVENT_CANCELLED" -> jdbc.update("UPDATE events SET status = 'CANCELLED' WHERE id = ?", event.getId());
                default -> { }
            }
            return verified(clock.instant().plusSeconds(60));
        });
        EventCheckInService service = service(remote, clock, provider);
        String request = service.start(executive.user.getId(), society.getId(), event.getId()).requestId();

        if ("EXECUTIVE_REMOVED".equals(change)) {
            assertThatThrownBy(() -> service.result(executive.user.getId(), society.getId(), event.getId(), request))
                    .isInstanceOf(AccessDeniedException.class);
            assertNoAdmission();
        } else {
            EventCheckInResult result = service.result(executive.user.getId(), society.getId(), event.getId(), request);
            if ("UNCHANGED".equals(change)) {
                assertThat(result.status()).isEqualTo(EventCheckInResult.Status.ADMITTED);
                assertOneMinimalAdmission();
            } else {
                assertThat(result.status()).isEqualTo(EventCheckInResult.Status.REFUSED);
                assertThat(result.reasonCode()).isEqualTo("EVENT_CANCELLED".equals(change)
                        ? "EVENT_NOT_RUNNING" : "MEMBERSHIP_NOT_CURRENT");
                assertNoAdmission();
            }
        }
    }

    @Test
    void staleEvidenceAtNanosecondPrecisionRollsBackAndAllowsTheNextPresentation() {
        Instant now = Instant.now().plusSeconds(2).truncatedTo(ChronoUnit.SECONDS).plusNanos(123_456_789);
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        var provider = mock(CredWorksMembershipProofClient.class);
        when(provider.start(any(), any(), any())).thenAnswer(ignored -> new CredWorksMembershipProofClient.Created(
                "test-remote-session", "test-capability", URI.create("urn:test:stale-proof"), now.plusSeconds(120)));
        when(provider.result(any(), any())).thenReturn(verified(now.minusNanos(1)));
        EventCheckInService service = service(remoteConfig(), clock, provider);
        UUID owner = executive.user.getId();
        String request = service.start(owner, society.getId(), event.getId()).requestId();

        EventCheckInResult result = service.result(owner, society.getId(), event.getId(), request);

        assertThat(result.status()).isEqualTo(EventCheckInResult.Status.REFUSED);
        assertThat(result.reasonCode()).isEqualTo("EVIDENCE_STALE");
        assertNoAdmission();
        assertThat(service.start(owner, society.getId(), event.getId()).requestId()).isNotEqualTo(request);
    }

    private static MembershipProofProperties remoteConfig() {
        return new MembershipProofProperties("credworks", "https://verifier.test", "test-token", "membership", "membership_proof",
                "urn:test:membership", "1", "SocietyMembershipCredential", "did:web:issuer.test", "did:web:verifier.test",
                "i".repeat(43), "v".repeat(43));
    }

    @Test
    void rollbackRemovesAttendanceAndVerificationAndDoesNotCacheASuccess() {
        UUID owner = executive.user.getId();
        String request = UUID.randomUUID().toString();
        Instant now = Instant.now();
        String binding = EventCheckInAccess.binding(config, society.getId(), event.getId());
        var allocation = store.start(owner, event.getId(), binding, now);
        store.publish(owner, event.getId(), allocation.fence(), request, URI.create("urn:test:rollback"), now,
                now.plusSeconds(120), "", "", now);
        var claim = store.claim(owner, event.getId(), request, binding, now);
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            assertThat(admission.admit(owner, society.getId(), event.getId(), request, claim, verified(now.plusSeconds(60))).status())
                    .isEqualTo(EventCheckInResult.Status.ADMITTED);
            assertOneMinimalAdmission();
            transaction.setRollbackOnly();
        });

        assertNoAdmission();
        assertThat(store.completed(owner, event.getId(), request, binding)).isEmpty();
        assertThat(store.claim(owner, event.getId(), request, binding, Instant.now()).state()).isEqualTo("CLAIMED");
    }

    @Test
    void nanosecondClockProducesTheSamePersistedTimeForTheFirstAndDuplicateAdmission() {
        Instant precise = Instant.now().plusSeconds(2).truncatedTo(ChronoUnit.SECONDS).plusNanos(123_456_789);
        EventCheckInService service = service(config, Clock.fixed(precise, ZoneOffset.UTC), mock(CredWorksMembershipProofClient.class));
        UUID owner = executive.user.getId();
        String firstRequest = service.start(owner, society.getId(), event.getId()).requestId();
        EventCheckInResult first = service.simulate(owner, society.getId(), event.getId(), firstRequest, membership.getId(),
                MembershipProofService.Outcome.VALID);
        String secondRequest = service.start(owner, society.getId(), event.getId()).requestId();
        EventCheckInResult duplicate = service.simulate(owner, society.getId(), event.getId(), secondRequest, membership.getId(),
                MembershipProofService.Outcome.VALID);

        assertThat(first.status()).isEqualTo(EventCheckInResult.Status.ADMITTED);
        assertThat(duplicate.status()).isEqualTo(EventCheckInResult.Status.ALREADY_CHECKED_IN);
        assertThat(first.checkedInAt()).isEqualTo(precise.truncatedTo(ChronoUnit.MICROS));
        assertThat(duplicate.checkedInAt()).isEqualTo(first.checkedInAt());
        assertOneMinimalAdmission();
    }

    private EventCheckInService service(MembershipProofProperties properties, Clock clock, CredWorksMembershipProofClient provider) {
        // The service's network phase runs outside a transaction; only the real admission method is transactional.
        EventCheckInAdmission transactionalAdmission = new EventCheckInAdmission(properties, store, societies, events, users,
                memberships, assignments, attendance, verifications, clock) {
            @Override
            public EventCheckInResult admit(UUID owner, UUID club, UUID selectedEvent, String request,
                    RedisMembershipProofStore.Claim claim, CredWorksMembershipProofClient.Decision proof) {
                var transaction = new TransactionTemplate(transactions);
                transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
                return transaction.execute(ignored -> super.admit(owner, club, selectedEvent, request, claim, proof));
            }
        };
        var access = new EventCheckInAccess(assignments, societies, users, memberships, events, clock);
        return new EventCheckInService(properties, store, provider, access, transactionalAdmission, events, attendance,
                memberships, org.mockito.Mockito.mock(CredentialCheckLog.class), clock);
    }

    private CredWorksMembershipProofClient.Decision verified(Instant deadline) {
        return new CredWorksMembershipProofClient.Decision(MembershipProofResult.Status.VERIFIED, null, membership.getId(),
                society.getId(), BigDecimal.valueOf(deadline.getEpochSecond()).add(BigDecimal.valueOf(deadline.getNano(), 9)));
    }

    @Test
    void simultaneousPresentationsFromIndependentExecutiveSessionsCreateOneOutcome() throws Exception {
        Browser second = executive(society);
        String firstRequest = start(executive);
        String secondRequest = start(second);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> concurrentAdmission(executive, firstRequest, ready, start));
            var other = workers.submit(() -> concurrentAdmission(second, secondRequest, ready, start));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            String one = first.get(20, TimeUnit.SECONDS);
            String two = other.get(20, TimeUnit.SECONDS);
            assertThat(List.of(JsonPath.<String>read(one, "$.status"), JsonPath.<String>read(two, "$.status")))
                    .containsExactlyInAnyOrder("ADMITTED", "ALREADY_CHECKED_IN");
            assertThat(JsonPath.<String>read(one, "$.checkedInAt"))
                    .isEqualTo(JsonPath.<String>read(two, "$.checkedInAt"));
        } finally {
            start.countDown();
        }
        assertOneMinimalAdmission();
    }

    private String concurrentAdmission(Browser browser, String request, CountDownLatch ready, CountDownLatch start)
            throws Exception {
        ready.countDown();
        assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
        return simulate(browser, request, membership.getId(), "VALID").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void assertOneMinimalAdmission() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_records WHERE event_id = ?", Integer.class,
                event.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM credential_verification_results WHERE user_id = ? "
                + "AND verification_purpose = 'EVENT_CHECK_IN'", Integer.class, holder.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_records a JOIN credential_verification_results v "
                + "ON a.verification_result_id = v.id WHERE a.event_id = ? AND a.user_id = ? AND v.user_id = a.user_id "
                + "AND v.verification_purpose = 'EVENT_CHECK_IN' AND v.verification_status = 'VALID' "
                + "AND v.application_id IS NULL AND v.verified_at = a.checked_in_at", Integer.class,
                event.getId(), holder.getId())).isEqualTo(1);
    }

    private void assertNoAdmission() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_records WHERE event_id = ?", Integer.class,
                event.getId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM credential_verification_results WHERE user_id = ? "
                + "AND verification_purpose = 'EVENT_CHECK_IN'", Integer.class, holder.getId())).isZero();
    }

    private String start(Browser browser) throws Exception {
        String body = browser.post(startUrl()).andExpect(status().isOk())
                .andExpect(jsonPath("$.requestedClaims.length()").value(3))
                .andExpect(jsonPath("$.requestedClaims[0]").value("membership_id"))
                .andExpect(jsonPath("$.requestedClaims[1]").value("society_id"))
                .andExpect(jsonPath("$.requestedClaims[2]").value("member"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.requestId");
    }

    private ResultActions simulate(Browser browser, String request, UUID member, String outcome) throws Exception {
        return browser.post(simulateUrl(request), simulation(member, outcome));
    }

    private static String simulation(UUID member, String outcome) {
        return "{\"membershipId\":\"" + member + "\",\"outcome\":\"" + outcome + "\"}";
    }

    private String eventsUrl() {
        return "/societies/" + society.getId() + "/events";
    }

    private String checkInEventsUrl() {
        return eventsUrl() + "/check-in";
    }

    private String startUrl() {
        return eventsUrl() + "/" + event.getId() + "/check-ins";
    }

    private String attendanceUrl() {
        return eventsUrl() + "/" + event.getId() + "/attendance";
    }

    private String resultUrl(String request) {
        return startUrl() + "/" + request + "/result";
    }

    private String simulateUrl(String request) {
        return startUrl() + "/" + request + "/simulate";
    }

    private Browser executive(Society club) throws Exception {
        Browser browser = signedIn();
        Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
        assignments.save(new RoleAssignment(browser.user, role, club, "Secretary"));
        membership(browser.user, club);
        return browser;
    }

    private Browser signedIn() throws Exception {
        Browser browser = browser();
        browser.perform(get("/auth/csrf")).andExpect(status().isNoContent());
        String body = browser.post("/auth/signin/start").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String request = JsonPath.read(body, "$.requestId");
        String identifier;
        do {
            identifier = "z" + ThreadLocalRandom.current().nextInt(1_000_000, 10_000_000);
        } while (users.findByStudentId(identifier).isPresent());
        wallet.present(request, SimulatedOutcome.VALID, identifier);
        browser.post("/auth/signin/result", "{\"requestId\":\"" + request + "\"}").andExpect(status().isOk());
        browser.user = users.findByStudentId(identifier).orElseThrow();
        userIds.add(browser.user.getId());
        return browser;
    }

    private Browser browser() {
        Browser browser = new Browser();
        browsers.add(browser);
        return browser;
    }

    private User user(String name) {
        User user = users.save(new User(name, UUID.randomUUID() + "@checkin.test", UserStatus.ACTIVE));
        userIds.add(user.getId());
        return user;
    }

    private Society society() {
        Society club = societies.save(new Society("checkin-" + UUID.randomUUID(), "Check-in Club", "About", SocietyStatus.APPROVED));
        societyIds.add(club.getId());
        return club;
    }

    private Membership membership(User user, Society club) {
        return memberships.save(new Membership(user, club, MembershipStatus.ACTIVE,
                Instant.now().minusSeconds(3600), Instant.now().plusSeconds(7200)));
    }

    private Event event(Society club, EventStatus state, Instant begins, Instant ends) {
        Event saved = events.save(new Event("checkin-" + UUID.randomUUID(), club, "Check-in Event", "About", "Room One",
                begins, ends, 50, EventEligibility.MEMBERS_ONLY, state));
        eventIds.add(saved.getId());
        return saved;
    }

    @AfterEach
    void removeOnlyCommittedTestFixtures() {
        for (UUID id : eventIds) {
            jdbc.update("DELETE FROM attendance_records WHERE event_id = ?", id);
            jdbc.update("DELETE FROM events WHERE id = ?", id);
        }
        for (UUID id : userIds) {
            jdbc.update("DELETE FROM credential_verification_results WHERE user_id = ?", id);
            jdbc.update("DELETE FROM role_assignments WHERE user_id = ?", id);
            jdbc.update("DELETE FROM memberships WHERE user_id = ?", id);
        }
        for (UUID id : societyIds) {
            jdbc.update("DELETE FROM societies WHERE id = ?", id);
        }
        for (UUID id : userIds) {
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
        for (Browser browser : browsers) {
            Cookie cookie = browser.cookies.get("JSESSIONID");
            if (cookie != null) {
                sessions.deleteById(new String(Base64.getDecoder().decode(cookie.getValue()), StandardCharsets.UTF_8));
            }
        }
        var keys = redis.keys(NAMESPACE + "*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    private final class Browser {
        private final Map<String, Cookie> cookies = new LinkedHashMap<>();
        private User user;

        private ResultActions post(String path) throws Exception {
            return perform(withCsrf(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)));
        }

        private ResultActions post(String path, String body) throws Exception {
            return perform(withCsrf(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path))
                    .contentType(MediaType.APPLICATION_JSON).content(body));
        }

        private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) {
            Cookie token = cookies.get("XSRF-TOKEN");
            assertThat(token).as("browser obtained the CSRF cookie").isNotNull();
            return request.header("X-XSRF-TOKEN", token.getValue());
        }

        private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
            if (!cookies.isEmpty()) {
                request.cookie(cookies.values().toArray(Cookie[]::new));
            }
            return mvc.perform(request).andDo(result -> {
                for (String header : result.getResponse().getHeaders("Set-Cookie")) {
                    for (HttpCookie cookie : HttpCookie.parse(header)) {
                        if (cookie.getValue().isEmpty() || cookie.getMaxAge() == 0) {
                            cookies.remove(cookie.getName());
                        } else {
                            cookies.put(cookie.getName(), new Cookie(cookie.getName(), cookie.getValue()));
                        }
                    }
                }
            });
        }
    }
}
