package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.renewal.MembershipRenewalRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {"app.seed.enabled=false", "unswsoc.vc.mode=simulated",
        "unswsoc.membership-renewal.mode=simulated", "unswsoc.membership-expiry.enabled=false"})
@AutoConfigureMockMvc
@Transactional
class MembershipRenewalControllerTests {
    @Autowired private MockMvc mvc;
    @Autowired private SessionRepository<?> sessions;
    @Autowired private SimulatedVcPlatformClient wallet;
    @Autowired private UserRepository users;
    @Autowired private RoleRepository roles;
    @Autowired private RoleAssignmentRepository assignments;
    @Autowired private SocietyRepository societies;
    @Autowired private MembershipRepository memberships;
    @Autowired private MembershipRenewalRepository renewals;
    private RedisTestBrowser browser;
    private User user;
    private Society society;
    private Membership membership;

    @BeforeEach
    void signedInCurrentMember() throws Exception {
        browser = new RedisTestBrowser(mvc, sessions);
        String identifier;
        do {
            identifier = "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
        } while (users.findByStudentId(identifier).isPresent());
        String start = browser.perform(post("/auth/signin/start").with(csrf())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String request = JsonPath.read(start, "$.requestId");
        wallet.present(request, SimulatedOutcome.VALID, identifier);
        browser.perform(post("/auth/signin/result").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"" + request + "\"}")).andExpect(status().isOk());
        user = users.findByStudentId(identifier).orElseThrow();
        society = societies.save(new Society("renewal-web-" + UUID.randomUUID(), "Web Renewal Club", "About", SocietyStatus.APPROVED));
        Instant now = Instant.now();
        membership = memberships.save(new Membership(user, society, MembershipStatus.ACTIVE,
                now.minusSeconds(90 * 86_400), now.plusSeconds(10 * 86_400)));
        memberships.flush();
    }

    @Test
    void authenticatedRequestIsPrivateResumableAndContainsNoIssuerOrWalletSecrets() throws Exception {
        browser.perform(get(base() + "/renewal-eligibility")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.eligible").value(true));
        String first = browser.perform(post(base() + "/renewals").with(csrf())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.walletUri").doesNotExist())
                .andExpect(jsonPath("$.idempotencyKey").doesNotExist())
                .andExpect(jsonPath("$.sourceIssuanceId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String renewalId = JsonPath.read(first, "$.renewalId");
        browser.perform(post(base() + "/renewals").with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.renewalId").value(renewalId));
        browser.perform(get("/me/renewals")).andExpect(status().isOk()).andExpect(jsonPath("$[0].renewalId").value(renewalId));
    }

    @Test
    void missingCsrfCannotRequestOrChangePolicy() throws Exception {
        executive();
        browser.perform(post(base() + "/renewals")).andExpect(status().isForbidden());
        browser.perform(put(base() + "/renewal-policy").contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false,\"windowDays\":30,\"approvalRequired\":false}"))
                .andExpect(status().isForbidden());
        assertThat(renewals.findAllByMembershipIdOrderByRequestedAtDesc(membership.getId())).isEmpty();
    }

    @Test
    void nonExecutiveAndSignedOutClientsCannotReviewOrConfigureRenewal() throws Exception {
        browser.perform(get(base() + "/renewals")).andExpect(status().isForbidden());
        browser.perform(get(base() + "/renewal-policy")).andExpect(status().isForbidden());
        mvc.perform(get(base() + "/renewal-eligibility")).andExpect(status().isUnauthorized());
        mvc.perform(post(base() + "/renewals").with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    void executiveQueueIsScopedAndRejectsInvalidPolicyAndRejectionInput() throws Exception {
        executive();
        String body = browser.perform(post(base() + "/renewals").with(csrf())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String renewalId = JsonPath.read(body, "$.renewalId");
        browser.perform(get(base() + "/renewals")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].renewalId").value(renewalId))
                .andExpect(jsonPath("$[0].walletUri").doesNotExist());
        Society other = societies.save(new Society("foreign-renewal-" + UUID.randomUUID(), "Other", "About", SocietyStatus.APPROVED));
        browser.perform(get("/societies/" + other.getId() + "/renewals")).andExpect(status().isForbidden());
        browser.perform(put(base() + "/renewal-policy").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":true,\"windowDays\":0,\"approvalRequired\":true}"))
                .andExpect(status().isBadRequest());
        browser.perform(post(base() + "/renewals/" + renewalId + "/reject").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        browser.perform(post(base() + "/renewals/" + renewalId + "/reject").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Please contact the society\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rejectionReason").doesNotExist());
        browser.perform(get("/me/renewals")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rejectionReason").value("Please contact the society"));
    }

    private String base() {
        return "/societies/" + society.getId();
    }

    private void executive() {
        Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
        assignments.saveAndFlush(new RoleAssignment(user, role, society, "President"));
    }
}
