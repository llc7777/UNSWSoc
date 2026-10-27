package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Role checks through HTTP. Every request carries a valid CSRF token, so a 403 here can only come
 * from the role check (CSRF failures are also 403), and each denied call is paired with an allowed
 * one on the same URL. Probe endpoints stand in for the real executive and admin endpoints and
 * count how often they actually run, so "nothing changes" is asserted, not assumed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@Import(RoleAccessTest.Probes.class)
class RoleAccessTest {

	@Autowired MockMvc mvc;
	@Autowired Probes probes;
	@Autowired UserRepository users;
	@Autowired RoleRepository roles;
	@Autowired RoleAssignmentRepository assignments;
	@Autowired SocietyRepository societies;
	@Autowired SimulatedVcPlatformClient wallet;

	private MockHttpSession session;
	private User user;

	@BeforeEach
	void signedInStudent() throws Exception {
		probes.reset();
		String zid = "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
		session = new MockHttpSession();
		String body = mvc.perform(post("/auth/signin/start").session(session).with(csrf()))
				.andReturn().getResponse().getContentAsString();
		String requestId = JsonPath.read(body, "$.requestId");
		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		mvc.perform(post("/auth/signin/result").session(session).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"" + requestId + "\"}"))
				.andExpect(status().isOk());
		user = users.findByStudentId(zid).orElseThrow();
	}

	@Test
	void studentIsDeniedEveryExecutiveAndAdminEndpointAndNothingRuns() throws Exception {
		UUID anySociety = society().getId();

		for (String url : new String[] {
				"/admin/probe", "/executive/probe", "/executive/societies/" + anySociety + "/probe",
				"/probe/admin-annotation", "/probe/societies/" + anySociety + "/executive-annotation"}) {
			call(url).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
		}

		assertThat(probes.runs()).isZero();
	}

	@Test
	void theRealSocietyAdminEndpointsAreClosedToStudentsAndOpenToAdmins() throws Exception {
		String approve = "/admin/societies/" + UUID.randomUUID() + "/approve";

		mvc.perform(get("/admin/societies/pending").session(session)).andExpect(status().isForbidden());
		call(approve).andExpect(status().isForbidden());

		assign(RoleName.ADMIN, null);

		mvc.perform(get("/admin/societies/pending").session(session)).andExpect(status().isOk());
	}

	@Test
	void executiveOfAnotherSocietyIsToldWhyAndNothingRuns() throws Exception {
		Society mine = society();
		Society other = society();
		assign(RoleName.EXECUTIVE, mine);

		call("/probe/societies/" + mine.getId() + "/executive-required").andExpect(status().isOk());
		call("/probe/societies/" + other.getId() + "/executive-required")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("NOT_SOCIETY_EXECUTIVE"))
				.andExpect(jsonPath("$.message").value("You are not an executive of this society. Nothing was changed."));
		assertThat(probes.runs()).isEqualTo(1);
	}

	@Test
	void roleDenialSaysSoAndIsLoggedWithoutPersonalData(CapturedOutput output) throws Exception {
		call("/admin/probe")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"))
				.andExpect(jsonPath("$.message").value("Your role cannot perform this action. Nothing was changed."));

		// Who, what and their role, so a denied attempt can be traced. Never a name or student number.
		assertThat(output.getOut())
				.contains("event=access_denied reason=role method=POST path=/admin/probe")
				.contains("userId=" + user.getId())
				.contains("roles=[STUDENT]")
				.doesNotContain(user.getStudentId());
	}

	@Test
	void missingCsrfTokenIsToldApartFromADeniedRole() throws Exception {
		mvc.perform(post("/admin/probe").session(session))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("CSRF_INVALID"));

		assertThat(probes.runs()).isZero();
	}

	@Test
	void signedOutCallerGets401AndNothingRuns() throws Exception {
		mvc.perform(post("/admin/probe").with(csrf())).andExpect(status().isUnauthorized());
		mvc.perform(post("/executive/probe").with(csrf())).andExpect(status().isUnauthorized());

		assertThat(probes.runs()).isZero();
	}

	@Test
	void adminReachesAdminEndpointsButNotExecutiveOnes() throws Exception {
		assign(RoleName.ADMIN, null);

		call("/admin/probe").andExpect(status().isOk());
		call("/probe/admin-annotation").andExpect(status().isOk());
		call("/executive/probe").andExpect(status().isForbidden());
		assertThat(probes.runs()).isEqualTo(2);
	}

	@Test
	void executiveIsLimitedToTheirOwnSociety() throws Exception {
		Society mine = society();
		Society other = society();
		assign(RoleName.EXECUTIVE, mine);

		call("/executive/probe").andExpect(status().isOk());
		call("/probe/societies/" + mine.getId() + "/executive-annotation").andExpect(status().isOk());
		call("/probe/societies/" + other.getId() + "/executive-annotation").andExpect(status().isForbidden());
		call("/admin/probe").andExpect(status().isForbidden());
		assertThat(probes.runs()).isEqualTo(2);
	}

	@Test
	void revokedRoleStopsWorkingInTheSameSession() throws Exception {
		RoleAssignment admin = assign(RoleName.ADMIN, null);
		call("/admin/probe").andExpect(status().isOk());

		assignments.delete(admin);

		call("/admin/probe").andExpect(status().isForbidden());
		assertThat(probes.runs()).isEqualTo(1);
	}

	@Test
	void suspendedStudentLosesTheSessionWithADistinctError() throws Exception {
		mvc.perform(get("/auth/me").session(session)).andExpect(status().isOk());

		suspend();

		mvc.perform(get("/auth/me").session(session))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
		assertThat(session.isInvalid()).isTrue();
	}

	@Test
	void suspendedExecutiveKeepsNoAccessInTheExistingSession() throws Exception {
		assign(RoleName.EXECUTIVE, society());
		call("/executive/probe").andExpect(status().isOk());

		suspend();

		call("/executive/probe").andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
		assertThat(probes.runs()).isEqualTo(1);
	}

	@Test
	void suspendedAdminKeepsNoAccessInTheExistingSession() throws Exception {
		assign(RoleName.ADMIN, null);
		call("/admin/probe").andExpect(status().isOk());
		call("/probe/admin-annotation").andExpect(status().isOk());

		suspend();

		call("/admin/probe").andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
		call("/probe/admin-annotation").andExpect(status().isUnauthorized());
		assertThat(probes.runs()).isEqualTo(2);
	}

	@Test
	void suspendedAdminIsRefusedAtSignIn() throws Exception {
		assign(RoleName.ADMIN, null);
		suspend();

		var fresh = new MockHttpSession();
		String body = mvc.perform(post("/auth/signin/start").session(fresh).with(csrf()))
				.andReturn().getResponse().getContentAsString();
		String requestId = JsonPath.read(body, "$.requestId");
		wallet.present(requestId, SimulatedOutcome.VALID, user.getStudentId());
		mvc.perform(post("/auth/signin/result").session(fresh).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"" + requestId + "\"}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
	}

	@Test
	void suspendedExecutiveIsRefusedAtSignIn() throws Exception {
		assign(RoleName.EXECUTIVE, society());
		suspend();

		var fresh = new MockHttpSession();
		String body = mvc.perform(post("/auth/signin/start").session(fresh).with(csrf()))
				.andReturn().getResponse().getContentAsString();
		String requestId = JsonPath.read(body, "$.requestId");
		wallet.present(requestId, SimulatedOutcome.VALID, user.getStudentId());
		mvc.perform(post("/auth/signin/result").session(fresh).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"" + requestId + "\"}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
		call("/executive/probe").andExpect(status().isUnauthorized());
		assertThat(probes.runs()).isZero();
	}

	@Test
	void reinstatingAnAccountDoesNotRevivePreviouslyEndedSession() throws Exception {
		assign(RoleName.ADMIN, null);
		suspend();
		call("/admin/probe").andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));

		// Another request on the same dead session is still refused, and so is one after reinstatement
		call("/admin/probe").andExpect(status().isUnauthorized());
		user.setStatus(UserStatus.ACTIVE);
		users.save(user);
		call("/admin/probe").andExpect(status().isUnauthorized());
		assertThat(probes.runs()).isZero();
	}

	@Test
	void suspendedSessionCallingAPublicEndpointIsEndedWithoutAnError() throws Exception {
		suspend();

		mvc.perform(post("/auth/signin/start").session(session).with(csrf())).andExpect(status().isOk());
		mvc.perform(get("/auth/me").session(session)).andExpect(status().isUnauthorized());
	}

	@Test
	void concurrentRequestsOnASuspendedSessionAllGetTheSameRefusal() throws Exception {
		assign(RoleName.ADMIN, null);
		suspend();

		int callers = 8;
		var ready = new CountDownLatch(callers);
		var go = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(callers);
		try {
			List<Future<Integer>> statuses = new ArrayList<>();
			for (int i = 0; i < callers; i++) {
				statuses.add(pool.submit(() -> {
					ready.countDown();
					go.await();
					return call("/admin/probe").andReturn().getResponse().getStatus();
				}));
			}
			ready.await();
			go.countDown();
			for (Future<Integer> status : statuses) {
				assertThat(status.get(10, TimeUnit.SECONDS)).isEqualTo(401);
			}
		} finally {
			pool.shutdownNow();
		}
		assertThat(session.isInvalid()).isTrue();
		assertThat(probes.runs()).isZero();
	}

	private void suspend() {
		user.setStatus(UserStatus.SUSPENDED);
		users.save(user);
	}

	private ResultActions call(String url) throws Exception {
		return mvc.perform(post(url).session(session).with(csrf()));
	}

	private Society society() {
		return societies.save(new Society("s-" + UUID.randomUUID(), "Society", "Test society", SocietyStatus.APPROVED));
	}

	private RoleAssignment assign(RoleName name, Society society) {
		Role role = roles.findById(name).orElseGet(() -> roles.save(new Role(name)));
		return assignments.save(new RoleAssignment(user, role, society));
	}

	@TestComponent
	@RestController
	public static class Probes {

		private final AtomicInteger runs = new AtomicInteger();

		// Public methods only: @PreAuthorize makes this a proxy, which would not forward field reads.
		public int runs() {
			return runs.get();
		}

		public void reset() {
			runs.set(0);
		}

		@PostMapping("/admin/probe")
		public String admin() {
			runs.incrementAndGet();
			return "ok";
		}

		@PostMapping("/executive/probe")
		public String executive() {
			runs.incrementAndGet();
			return "ok";
		}

		/** Not under /admin, so only the annotation protects it. */
		@PostMapping("/probe/admin-annotation")
		@PreAuthorize("hasRole('ADMIN')")
		public String adminByAnnotation() {
			runs.incrementAndGet();
			return "ok";
		}

		/** The variant that says why: not an executive of this society. */
		@PostMapping("/probe/societies/{societyId}/executive-required")
		@PreAuthorize("@access.requireExecutiveOf(#societyId)")
		public String executiveRequired(@PathVariable UUID societyId) {
			runs.incrementAndGet();
			return "ok";
		}

		@PostMapping("/probe/societies/{societyId}/executive-annotation")
		@PreAuthorize("@access.isExecutiveOf(#societyId)")
		public String executiveOfSociety(@PathVariable UUID societyId) {
			runs.incrementAndGet();
			return "ok";
		}

		/** The URL rule alone must protect this one, with no annotation. */
		@PostMapping("/executive/societies/{societyId}/probe")
		public String unannotatedExecutiveRoute(@PathVariable UUID societyId) {
			runs.incrementAndGet();
			return "ok";
		}
	}
}
