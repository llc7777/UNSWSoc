package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.ApplicationResponse;
import com.unswsoc.backend.dto.MyMembershipResponse;
import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipApplication;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.AlreadyMemberException;
import com.unswsoc.backend.exception.ApplicationAlreadyPendingException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@Transactional
class MembershipApplicationTests {

	private static final Instant JAN = Instant.parse("2026-01-01T00:00:00Z");
	private static final Instant FEB = Instant.parse("2026-02-01T00:00:00Z");
	private static final Instant FAR_FUTURE = Instant.parse("2099-12-31T00:00:00Z");

	@Autowired
	private MembershipApplicationService service;

	@Autowired
	private MembershipApplicationRepository applications;

	@Autowired
	private MembershipRepository memberships;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private UserRepository users;

	private User student;
	private User reviewer;
	private Society chess;

	@BeforeEach
	void createData() {
		student = users.save(new User("Apply Student", "apply.student@example.test", UserStatus.ACTIVE));
		reviewer = users.save(new User("Apply Reviewer", "apply.reviewer@example.test", UserStatus.ACTIVE));
		chess = society("Apply Chess Club", SocietyStatus.APPROVED);
	}

	private Society society(String name, SocietyStatus status) {
		return societies.save(new Society(SocietyService.slugOf(name), name, "About " + name, status));
	}

	@Test
	void applyCreatesPendingApplication() {
		ApplicationResponse response = service.apply(student.getId(), chess.getId());

		assertEquals(ApplicationStatus.PENDING, response.status());
		assertEquals(chess.getId(), response.societyId());
		assertEquals("Apply Chess Club", response.societyName());
	}

	@Test
	void secondPendingApplicationIsRefused() {
		service.apply(student.getId(), chess.getId());

		assertThrows(ApplicationAlreadyPendingException.class,
				() -> service.apply(student.getId(), chess.getId()));
	}

	@Test
	void activeMemberIsRefused() {
		memberships.save(new Membership(student, chess, MembershipStatus.ACTIVE, JAN, null));

		assertThrows(AlreadyMemberException.class, () -> service.apply(student.getId(), chess.getId()));
	}

	@Test
	void studentCanReapplyAfterRejection() {
		applications.saveAndFlush(new MembershipApplication(student, chess, ApplicationStatus.REJECTED,
				JAN, FEB, reviewer));

		ApplicationResponse response = service.apply(student.getId(), chess.getId());

		assertEquals(ApplicationStatus.PENDING, response.status());
	}

	@Test
	void societyThatIsMissingOrNotApprovedIsNotFound() {
		Society pending = society("Apply Pending Club", SocietyStatus.PENDING);

		assertThrows(SocietyNotFoundException.class, () -> service.apply(student.getId(), pending.getId()));
		assertThrows(SocietyNotFoundException.class, () -> service.apply(student.getId(), UUID.randomUUID()));
	}

	@Test
	void suspendedStudentIsRefused() {
		User suspended = users.save(new User("Apply Suspended", "apply.suspended@example.test",
				UserStatus.SUSPENDED));

		assertThrows(AccessDeniedException.class, () -> service.apply(suspended.getId(), chess.getId()));
	}

	@Test
	void mineListsOnlyOwnApplicationsNewestFirst() {
		Society coding = society("Apply Coding Club", SocietyStatus.APPROVED);
		applications.save(new MembershipApplication(student, chess, ApplicationStatus.REJECTED, JAN, FEB, reviewer));
		applications.save(new MembershipApplication(student, coding, ApplicationStatus.PENDING, FEB, null, null));
		applications.save(new MembershipApplication(reviewer, chess, ApplicationStatus.PENDING, FEB, null, null));

		List<String> names = service.mine(student.getId()).stream()
				.map(ApplicationResponse::societyName).toList();

		assertEquals(List.of("Apply Coding Club", "Apply Chess Club"), names);
	}

	@Test
	void membershipsListActiveMembershipWithSocietyName() {
		memberships.save(new Membership(student, chess, MembershipStatus.ACTIVE, JAN, FAR_FUTURE));

		List<MyMembershipResponse> mine = service.memberships(student.getId());

		assertEquals(1, mine.size());
		assertEquals(chess.getId(), mine.get(0).societyId());
		assertEquals("Apply Chess Club", mine.get(0).societyName());
		assertEquals(MembershipStatus.ACTIVE, mine.get(0).status());
		assertEquals(FAR_FUTURE, mine.get(0).expiresAt());
	}

	@Test
	void activeMembershipPastItsExpiryIsReportedExpired() {
		memberships.save(new Membership(student, chess, MembershipStatus.ACTIVE, JAN, FEB));

		assertEquals(MembershipStatus.EXPIRED, service.memberships(student.getId()).get(0).status());
	}

	@Test
	void revokedAndExpiredMembershipsKeepTheirStatus() {
		Society coding = society("Apply Coding Club", SocietyStatus.APPROVED);
		memberships.save(new Membership(student, chess, MembershipStatus.REVOKED, JAN, FAR_FUTURE));
		memberships.save(new Membership(student, coding, MembershipStatus.EXPIRED, JAN, FEB));

		List<MembershipStatus> statuses = service.memberships(student.getId()).stream()
				.map(MyMembershipResponse::status).sorted().toList();

		assertEquals(List.of(MembershipStatus.EXPIRED, MembershipStatus.REVOKED), statuses);
	}

	@Test
	void membershipsListOnlyTheStudentsOwn() {
		memberships.save(new Membership(reviewer, chess, MembershipStatus.ACTIVE, JAN, FAR_FUTURE));

		assertEquals(List.of(), service.memberships(student.getId()));
	}

	@Test
	void memberWhoseMembershipHasLapsedCanApplyAgain() {
		memberships.save(new Membership(student, chess, MembershipStatus.ACTIVE, JAN, FEB));

		ApplicationResponse response = service.apply(student.getId(), chess.getId());

		assertEquals(ApplicationStatus.PENDING, response.status());
	}
}