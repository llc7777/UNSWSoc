package com.unswsoc.backend.proof;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteRepository;
import com.unswsoc.backend.service.MembershipHistory;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import jakarta.servlet.http.Cookie;
import java.net.HttpCookie;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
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
import org.springframework.session.SessionRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Voting, end to end over HTTP (H18CBANANA-77, extending #36): committed PostgreSQL rows, real Redis sessions and
 * proof state, the simulated wallet and the browser's CSRF cookie. Nothing here uses a real wallet or CredWorks,
 * so a pass proves the portal's own refusals, not the provider's.
 *
 * <p>Every case ends with the same question: how many participation and ballot rows exist for this vote.
 */
@SpringBootTest(properties = {"app.seed.enabled=false", "unswsoc.vc.mode=simulated",
        "unswsoc.membership-proof.mode=simulated", "unswsoc.membership-expiry.enabled=false"})
@AutoConfigureMockMvc
class VotingIntegrationTests {
    private static final String NAMESPACE = "unswsoc:test:voting:" + UUID.randomUUID();

    @DynamicPropertySource
    static void isolatedRedisNamespace(DynamicPropertyRegistry registry) {
        registry.add("unswsoc.vc.redis-namespace", () -> NAMESPACE);
    }

    @Autowired private MockMvc mvc;
    @Autowired private SessionRepository<?> sessions;
    @Autowired private SimulatedVcPlatformClient wallet;
    @Autowired private UserRepository users;
    @Autowired private SocietyRepository societies;
    @Autowired private MembershipRepository memberships;
    @Autowired private MembershipHistory history;
    @Autowired private VoteRepository votes;
    @Autowired private VoteOptionRepository options;
    @Autowired private RedisMembershipProofStore store;
    @Autowired private MembershipProofProperties config;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StringRedisTemplate redis;

    private final List<UUID> userIds = new ArrayList<>();
    private final List<UUID> societyIds = new ArrayList<>();
    private final List<UUID> voteIds = new ArrayList<>();
    private final List<Browser> browsers = new ArrayList<>();
    private Society society;
    private Vote vote;
    private VoteOption option;
    private Browser voter;
    private Membership membership;

    @BeforeEach
    void committedFixtures() throws Exception {
        society = society();
        vote = vote(society);
        option = options.save(new VoteOption(vote, "Alex", 1));
        voter = signedIn();
        membership = membership(voter.user, society);
    }

    @Test
    void aVerifiedMemberCastsOneBallotAndTheReceiptRevealsNothingElse() throws Exception {
        String request = startProof(voter);
        simulate(voter, request, "VALID").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VERIFIED"));

        cast(voter).andExpect(status().isCreated()).andExpect(jsonPath("$.castAt").doesNotExist());

        voter.get(ballotUrl()).andExpect(status().isOk()).andExpect(jsonPath("$.voted").value(true));
        assertStored(1, 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"EXPIRED", "REVOKED", "WRONG_SOCIETY", "INVALID", "SERVICE_UNAVAILABLE"})
    void unsuccessfulCredentialEvidenceNeverAllowsABallot(String outcome) throws Exception {
        String request = startProof(voter);

        simulate(voter, request, outcome).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SERVICE_UNAVAILABLE".equals(outcome) ? "UNAVAILABLE" : "REFUSED"));

        cast(voter).andExpect(status().isPreconditionRequired());
        assertStored(0, 0);
        assertThat(provenFor(voter)).isZero();
    }

    @Test
    void anotherMembersCredentialIsRefusedForThisVoter() throws Exception {
        Membership other = membership(user("Other Member"), society);
        String request = startProof(voter);
        store.answer(voter.user.getId(), vote.getId(), request, config.fingerprint(), Instant.now(), "VALID",
                other.getEffectiveCredentialReference());

        voter.post(proofUrl() + "/" + request + "/result", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSED"))
                .andExpect(jsonPath("$.reasonCode").value("NOT_VOTERS_MEMBERSHIP"));

        cast(voter).andExpect(status().isPreconditionRequired());
        assertStored(0, 0);
    }

    @ParameterizedTest
    @EnumSource(value = MembershipStatus.class, names = {"REVOKED", "EXPIRED"})
    void aValidPresentationCannotOverrideTheLocalMembershipStatus(MembershipStatus state) throws Exception {
        String request = startProof(voter);
        jdbc.update("UPDATE memberships SET status = ? WHERE id = ?", state.name(), membership.getId());

        // The portal's own status check stops the request before the wallet's answer is even read
        simulate(voter, request, "VALID").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_" + state.name()));

        cast(voter).andExpect(status().isForbidden());
        assertStored(0, 0);
    }

    @ParameterizedTest
    @EnumSource(value = MembershipStatus.class, names = {"REVOKED", "EXPIRED"})
    void aProofVerifiedBeforeTheMembershipEndedCannotCastABallot(MembershipStatus state) throws Exception {
        verifiedProof();
        jdbc.update("UPDATE memberships SET status = ? WHERE id = ?", state.name(), membership.getId());

        cast(voter).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_" + state.name()));
        assertStored(0, 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLOSED", "CANCELLED"})
    void aProofVerifiedBeforeTheVoteEndedCannotCastABallot(String state) throws Exception {
        verifiedProof();
        jdbc.update("UPDATE votes SET status = ? WHERE id = ?", state, vote.getId());

        cast(voter).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VOTE_NOT_OPEN"));
        startProofRequest(voter).andExpect(status().isConflict());
        assertStored(0, 0);
    }

    @Test
    void aProofVerifiedBeforeTheSocietyWasSuspendedCannotCastABallot() throws Exception {
        verifiedProof();
        jdbc.update("UPDATE societies SET status = 'SUSPENDED' WHERE id = ?", society.getId());

        cast(voter).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SOCIETY_SUSPENDED"));
        assertStored(0, 0);
    }

    @Test
    void theSameProofCannotVoteTwice() throws Exception {
        verifiedProof();
        cast(voter).andExpect(status().isCreated());

        cast(voter).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_VOTED"));
        startProofRequest(voter).andExpect(status().isConflict());
        assertStored(1, 1);
    }

    @Test
    void simultaneousBallotsFromOneMemberCreateOneBallot() throws Exception {
        verifiedProof();
        List<Integer> codes = inParallel(() -> cast(voter).andReturn().getResponse().getStatus(),
                () -> cast(voter).andReturn().getResponse().getStatus(),
                () -> cast(voter).andReturn().getResponse().getStatus());

        assertThat(codes).filteredOn(code -> code == 201).hasSize(1);
        assertThat(codes).filteredOn(code -> code != 201).allMatch(code -> code == 409 || code == 428);
        assertStored(1, 1);
    }

    @Test
    void aLostAnswerDoesNotLoseTheProofOrAllowASecondBallot() throws Exception {
        String request = startProof(voter);
        // The client never reads this response, as if the connection dropped
        simulate(voter, request, "VALID").andExpect(status().isOk());

        // Asking again within the request's life reads the same wallet answer. It records another verification
        // row and replaces the one waiting proof, so there is still only one proof that can back a ballot.
        voter.post(proofUrl() + "/" + request + "/result", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VERIFIED"));

        cast(voter).andExpect(status().isCreated());
        cast(voter).andExpect(status().isConflict());
        assertStored(1, 1);
    }

    @Test
    void aProviderOutageIsRetryableNeverAllowsABallotAndOnlyAffectsThatMember() throws Exception {
        String request = startProof(voter);
        simulate(voter, request, "SERVICE_UNAVAILABLE").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNAVAILABLE"));
        // Asking again is allowed and still gives no permission
        voter.post(proofUrl() + "/" + request + "/result", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNAVAILABLE"));
        cast(voter).andExpect(status().isPreconditionRequired());
        assertStored(0, 0);
        assertThat(provenFor(voter)).isZero();

        // Another member's own check is not held up by it
        Browser other = signedIn();
        membership(other.user, society);
        simulate(other, startProof(other), "VALID").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VERIFIED"));
        cast(other).andExpect(status().isCreated());
        assertStored(1, 1);
    }

    @Test
    void anotherMemberCannotPollOrAnswerMyProofRequest() throws Exception {
        Browser other = signedIn();
        membership(other.user, society);
        String request = startProof(voter);

        other.post(proofUrl() + "/" + request + "/result", "").andExpect(status().isNotFound());
        other.post(proofUrl() + "/" + request + "/simulate", "{\"outcome\":\"VALID\"}").andExpect(status().isNotFound());
        cast(other).andExpect(status().isPreconditionRequired());
        assertStored(0, 0);
    }

    @Test
    void ballotsNeedASignedInMemberOfThisSociety() throws Exception {
        Browser signedOut = new Browser();
        browsers.add(signedOut);
        signedOut.get("/auth/csrf").andExpect(status().isNoContent());
        startProofRequest(signedOut).andExpect(status().isUnauthorized());
        signedOut.post(ballotsUrl(), "{\"optionId\":\"" + option.getId() + "\"}").andExpect(status().isUnauthorized());

        Browser outsider = signedIn();
        startProofRequest(outsider).andExpect(status().isForbidden());
        cast(outsider).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));

        Browser otherSociety = signedIn();
        membership(otherSociety.user, society());
        startProofRequest(otherSociety).andExpect(status().isForbidden());
        assertStored(0, 0);
    }

    @Test
    void everyPostRequiresTheCurrentCsrfCookieAndHeader() throws Exception {
        voter.postWithoutCsrf(proofUrl()).andExpect(status().isForbidden());
        voter.postWithoutCsrf(ballotsUrl()).andExpect(status().isForbidden());
        assertStored(0, 0);
    }

    @AfterEach
    void removeOnlyCommittedTestFixtures() {
        for (UUID id : voteIds) {
            jdbc.update("DELETE FROM vote_ballots WHERE vote_id = ?", id);
            jdbc.update("DELETE FROM vote_participations WHERE vote_id = ?", id);
            jdbc.update("DELETE FROM vote_options WHERE vote_id = ?", id);
            jdbc.update("DELETE FROM votes WHERE id = ?", id);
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
                sessions.deleteById(new String(java.util.Base64.getDecoder().decode(cookie.getValue()),
                        java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        var keys = redis.keys(NAMESPACE + "*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    private void verifiedProof() throws Exception {
        simulate(voter, startProof(voter), "VALID").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VERIFIED"));
    }

    private void assertStored(int participations, int ballots) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vote_participations WHERE vote_id = ?", Integer.class,
                vote.getId())).as("participations").isEqualTo(participations);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vote_ballots WHERE vote_id = ?", Integer.class,
                vote.getId())).as("ballots").isEqualTo(ballots);
    }

    private int provenFor(Browser browser) {
        return jdbc.queryForObject("SELECT count(*) FROM credential_verification_results WHERE user_id = ? "
                + "AND verification_purpose = 'VOTING_ELIGIBILITY'", Integer.class, browser.user.getId());
    }

    private String startProof(Browser browser) throws Exception {
        String body = startProofRequest(browser).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.requestId");
    }

    private ResultActions startProofRequest(Browser browser) throws Exception {
        return browser.post(proofUrl(), "");
    }

    private ResultActions simulate(Browser browser, String request, String outcome) throws Exception {
        return browser.post(proofUrl() + "/" + request + "/simulate", "{\"outcome\":\"" + outcome + "\"}");
    }

    private ResultActions cast(Browser browser) throws Exception {
        return browser.post(ballotsUrl(), "{\"optionId\":\"" + option.getId() + "\"}");
    }

    @SafeVarargs
    private static <T> List<T> inParallel(Callable<T>... tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> running = new ArrayList<>();
            for (Callable<T> task : tasks) {
                running.add(pool.submit(() -> {
                    go.await();
                    return task.call();
                }));
            }
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : running) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private String societyUrl() {
        return "/societies/" + society.getId() + "/votes/" + vote.getId();
    }

    private String proofUrl() {
        return societyUrl() + "/proofs";
    }

    private String ballotsUrl() {
        return societyUrl() + "/ballots";
    }

    private String ballotUrl() {
        return societyUrl() + "/ballot";
    }

    private Browser signedIn() throws Exception {
        Browser browser = new Browser();
        browsers.add(browser);
        browser.get("/auth/csrf").andExpect(status().isNoContent());
        String body = browser.post("/auth/signin/start", "").andExpect(status().isOk())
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

    private User user(String name) {
        User saved = users.save(new User(name, UUID.randomUUID() + "@voting.test",
                com.unswsoc.backend.entity.UserStatus.ACTIVE));
        userIds.add(saved.getId());
        return saved;
    }

    private Society society() {
        Society club = societies.save(new Society("voting-" + UUID.randomUUID(), "Voting Club", "About",
                SocietyStatus.APPROVED));
        societyIds.add(club.getId());
        return club;
    }

    private Membership membership(User user, Society club) {
        Membership saved = memberships.save(new Membership(user, club, MembershipStatus.ACTIVE,
                Instant.now().minus(30, ChronoUnit.DAYS), Instant.now().plus(30, ChronoUnit.DAYS)));
        // Record history like a real approval, or the member fails the cut-off check
        history.joined(saved);
        return saved;
    }

    private Vote vote(Society club) {
        Instant now = Instant.now();
        Vote saved = votes.save(new Vote("voting-" + UUID.randomUUID(), club, "President", "",
                now.minus(1, ChronoUnit.HOURS), now.plus(1, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS),
                VoteStatus.OPEN));
        voteIds.add(saved.getId());
        return saved;
    }

    /** A MockMvc browser that keeps its cookies, including the CSRF token, and is safe to share across threads. */
    private final class Browser {
        private final Map<String, Cookie> cookies = new ConcurrentHashMap<>();
        private User user;

        private ResultActions get(String path) throws Exception {
            return perform(MockMvcRequestBuilders.get(path));
        }

        private ResultActions post(String path, String body) throws Exception {
            MockHttpServletRequestBuilder request = withCsrf(MockMvcRequestBuilders.post(path));
            if (!body.isEmpty()) {
                request.contentType(MediaType.APPLICATION_JSON).content(body);
            }
            return perform(request);
        }

        private ResultActions postWithoutCsrf(String path) throws Exception {
            return perform(MockMvcRequestBuilders.post(path));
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
