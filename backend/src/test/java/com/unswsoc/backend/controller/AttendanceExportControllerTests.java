package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.jayway.jsonpath.JsonPath;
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
import com.unswsoc.backend.repository.AttendanceRecordRepository;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.MockMvc;

/** The attendance export through HTTP, signed in for real: this society's executives only, ended events only. */
@SpringBootTest(properties = "app.seed.enabled=false")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class AttendanceExportControllerTests {

	@Autowired MockMvc mvc;
	@Autowired SessionRepository<?> sessions;
	@Autowired SimulatedVcPlatformClient wallet;
	@Autowired UserRepository users;
	@Autowired RoleRepository roles;
	@Autowired RoleAssignmentRepository assignments;
	@Autowired SocietyRepository societies;
	@Autowired EventRepository events;
	@Autowired AttendanceRecordRepository attendance;
	@Autowired CredentialVerificationResultRepository verifications;

	private RedisTestBrowser browser;
	private User user;
	private Society society;
	private String attendeeZid;

	@BeforeEach
	void signedInStudent() throws Exception {
		browser = new RedisTestBrowser(mvc, sessions);
		String zid = "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
		String started = browser.perform(post("/auth/signin/start").with(csrf()))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String requestId = JsonPath.read(started, "$.requestId");
		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		browser.perform(post("/auth/signin/result").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"requestId\":\"" + requestId + "\"}")).andExpect(status().isOk());
		user = users.findByStudentId(zid).orElseThrow();
		society = societies.save(new Society("ax-" + UUID.randomUUID(), "Export Society", "Test",
				SocietyStatus.APPROVED));
	}

	private void makeExecutive() {
		Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		assignments.save(new RoleAssignment(user, role, society));
	}

	private Event event(Instant starts, Instant ends) {
		return events.save(new Event("ax-" + UUID.randomUUID(), society, "Build Night", "", "J17", starts, ends, 40,
				EventEligibility.MEMBERS_ONLY, EventStatus.PUBLISHED));
	}

	private Event endedEventWithOneVerifiedAttendee() {
		Instant starts = Instant.now().minus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
		Event ended = event(starts, starts.plus(3, ChronoUnit.HOURS));
		attendeeZid = "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
		User attendee = new User("Alex N.", "ax-" + UUID.randomUUID() + "@example.test", UserStatus.ACTIVE);
		attendee.linkStudentId(attendeeZid);
		users.save(attendee);
		Instant at = starts.plus(10, ChronoUnit.MINUTES);
		var proof = verifications.save(new CredentialVerificationResult(attendee, null,
				VerificationPurpose.EVENT_CHECK_IN, VerificationStatus.VALID, at));
		attendance.save(new AttendanceRecord(ended, attendee, proof, at));
		return ended;
	}

	private String url(Event event) {
		return "/societies/" + society.getId() + "/events/" + event.getId() + "/attendance/export";
	}

	@Test
	void anExecutiveSeesTheVerifiedAttendanceAndDownloadsItAsASpreadsheet(CapturedOutput output) throws Exception {
		makeExecutive();
		Event ended = endedEventWithOneVerifiedAttendee();

		browser.perform(get(url(ended))).andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.eventTitle").value("Build Night"))
				.andExpect(jsonPath("$.total").value(1))
				.andExpect(jsonPath("$.attendees[0].displayName").value("Alex N."))
				// zIDs are only in the spreadsheet, not the page
				.andExpect(jsonPath("$.attendees[0].studentId").doesNotExist());

		// The page's apiFetch always asks for JSON; the spreadsheet still comes back
		byte[] file = browser.perform(get(url(ended) + ".xlsx").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Type",
						"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
				.andExpect(header().string("Content-Disposition",
						"attachment; filename=\"" + ended.getSlug() + "-attendance.xlsx\""))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andReturn().getResponse().getContentAsByteArray();
		try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(file))) {
			Sheet sheet = workbook.getSheet("Attendance");
			assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Build Night");
			assertThat(sheet.getRow(4).getCell(0).getStringCellValue()).isEqualTo("Alex N.");
			assertThat(sheet.getRow(4).getCell(1).getStringCellValue()).isEqualTo(attendeeZid);
			assertThat(sheet.getRow(4).getCell(3).getStringCellValue()).isEqualTo("Credential-verified");
			assertThat((int) sheet.getRow(6).getCell(1).getNumericCellValue()).isEqualTo(1);
		}

		// Who exported which event, and how many rows, but nothing about the attendees themselves
		assertThat(output.getOut())
				.contains("event=attendance_export userId=" + user.getId() + " societyId=" + society.getId()
						+ " eventId=" + ended.getId() + " rows=1")
				.doesNotContain(attendeeZid)
				.doesNotContain("Alex N.");
	}

	@Test
	void aStudentWhoIsNotAnExecutiveCannotExport() throws Exception {
		Event ended = endedEventWithOneVerifiedAttendee();

		browser.perform(get(url(ended))).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("NOT_SOCIETY_EXECUTIVE"));
		browser.perform(get(url(ended) + ".xlsx")).andExpect(status().isForbidden());
	}

	@Test
	void anEventThatIsStillRunningCannotBeExportedYet() throws Exception {
		makeExecutive();
		Event running = event(Instant.now().minus(1, ChronoUnit.HOURS), Instant.now().plus(1, ChronoUnit.HOURS));

		browser.perform(get(url(running) + ".xlsx")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("EVENT_NOT_ENDED"));
	}

	@Test
	void signedOutCallerGets401() throws Exception {
		Event ended = endedEventWithOneVerifiedAttendee();

		mvc.perform(get(url(ended) + ".xlsx")).andExpect(status().isUnauthorized());
	}
}
