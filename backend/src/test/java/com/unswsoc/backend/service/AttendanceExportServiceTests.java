package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.unswsoc.backend.dto.AttendanceExport;
import com.unswsoc.backend.dto.AttendanceExportRow;
import com.unswsoc.backend.entity.AttendanceRecord;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.exception.EventCancelledException;
import com.unswsoc.backend.exception.EventNotEndedException;
import com.unswsoc.backend.exception.EventNotFoundException;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.repository.AttendanceRecordRepository;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@Transactional
class AttendanceExportServiceTests {

	private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);

	@Autowired
	private AttendanceExportService service;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private UserRepository users;

	@Autowired
	private RoleRepository roles;

	@Autowired
	private RoleAssignmentRepository assignments;

	@Autowired
	private EventRepository events;

	@Autowired
	private AttendanceRecordRepository attendance;

	@Autowired
	private CredentialVerificationResultRepository verifications;

	private Society robotics;
	private User executive;

	@BeforeEach
	void societyWithExecutive() {
		robotics = societies.save(new Society("export-robotics", "Robotics Club", "We build robots",
				SocietyStatus.APPROVED));
		executive = users.save(new User("Export Exec", "export.exec@example.test", UserStatus.ACTIVE));
		Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		assignments.save(new RoleAssignment(executive, role, robotics));
	}

	private Event event(Society society, Instant starts, Instant ends) {
		return events.save(new Event("export-" + starts.toEpochMilli() + "-" + society.getSlug(), society, "Build Night",
				"", "J17", starts, ends, 40, EventEligibility.MEMBERS_ONLY, EventStatus.PUBLISHED));
	}

	private Event endedEvent() {
		Instant starts = NOW.minus(2, ChronoUnit.DAYS);
		return event(robotics, starts, starts.plus(3, ChronoUnit.HOURS));
	}

	private User student(String name, String zid) {
		User user = new User(name, zid + "@example.test", UserStatus.ACTIVE);
		user.linkStudentId(zid);
		return users.save(user);
	}

	private void checkIn(Event event, User user, Instant at, boolean verified) {
		CredentialVerificationResult proof = verified
				? verifications.save(new CredentialVerificationResult(user, null, VerificationPurpose.EVENT_CHECK_IN,
						VerificationStatus.VALID, at))
				: null;
		attendance.save(new AttendanceRecord(event, user, proof, at));
	}

	@Test
	void exportsOnlyVerifiedAttendeesLatestCheckInFirst() {
		Event ended = endedEvent();
		Instant opened = ended.getStartsAt();
		checkIn(ended, student("Grace", "z5000002"), opened.plus(20, ChronoUnit.MINUTES), true);
		checkIn(ended, student("Ada", "z5000001"), opened.plus(5, ChronoUnit.MINUTES), true);
		checkIn(ended, student("Unverified", "z5000003"), opened.plus(10, ChronoUnit.MINUTES), false);

		AttendanceExport export = service.export(executive.getId(), robotics.getId(), ended.getId());

		assertEquals(2, export.total());
		assertEquals("Build Night", export.eventTitle());
		assertEquals(List.of(
				new AttendanceExportRow("Grace", "z5000002", opened.plus(20, ChronoUnit.MINUTES)),
				new AttendanceExportRow("Ada", "z5000001", opened.plus(5, ChronoUnit.MINUTES))), export.attendees());
	}

	@Test
	void studentsAndOtherSocietiesExecutivesCannotExport() {
		Event ended = endedEvent();
		User student = student("Student", "z5000009");
		Society chess = societies.save(new Society("export-chess", "Chess Club", "We play chess",
				SocietyStatus.APPROVED));
		User chessExec = users.save(new User("Chess Exec", "export.chess@example.test", UserStatus.ACTIVE));
		assignments.save(new RoleAssignment(chessExec, roles.findById(RoleName.EXECUTIVE).orElseThrow(), chess));

		assertThrows(NotSocietyExecutiveException.class,
				() -> service.export(student.getId(), robotics.getId(), ended.getId()));
		assertThrows(NotSocietyExecutiveException.class,
				() -> service.export(chessExec.getId(), robotics.getId(), ended.getId()));
	}

	@Test
	void anEventThatHasNotEndedCannotBeExportedYet() {
		Event running = event(robotics, NOW.minus(1, ChronoUnit.HOURS), NOW.plus(1, ChronoUnit.HOURS));

		assertThrows(EventNotEndedException.class,
				() -> service.export(executive.getId(), robotics.getId(), running.getId()));
	}

	@Test
	void anotherSocietysEventIsNotFoundThroughThisSociety() {
		Society chess = societies.save(new Society("export-chess", "Chess Club", "We play chess",
				SocietyStatus.APPROVED));
		Instant starts = NOW.minus(2, ChronoUnit.DAYS);
		Event chessEvent = event(chess, starts, starts.plus(1, ChronoUnit.HOURS));

		assertThrows(EventNotFoundException.class,
				() -> service.export(executive.getId(), robotics.getId(), chessEvent.getId()));
	}

	@Test
	void aCancelledEventHasNoAttendanceToExport() {
		Instant starts = NOW.minus(2, ChronoUnit.DAYS);
		Event cancelled = events.save(new Event("export-cancelled", robotics, "Called off", "", "J17", starts,
				starts.plus(2, ChronoUnit.HOURS), 40, EventEligibility.MEMBERS_ONLY, EventStatus.CANCELLED));

		assertThrows(EventCancelledException.class,
				() -> service.export(executive.getId(), robotics.getId(), cancelled.getId()));
	}
}
