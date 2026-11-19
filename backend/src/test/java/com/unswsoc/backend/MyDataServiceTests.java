package com.unswsoc.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;

import com.unswsoc.backend.config.ActivityDataSeeder;
import com.unswsoc.backend.config.DataSeeder;
import com.unswsoc.backend.dto.MyDataResponse;
import com.unswsoc.backend.dto.MyDataResponse.Kind;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.service.MembershipHistory;
import com.unswsoc.backend.service.MyDataService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** The counts match the mock personas' documented records, so the dashboard shows what is really stored. */
@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@Transactional
class MyDataServiceTests {

	@Autowired MyDataService service;
	@Autowired UserRepository users;
	@Autowired SocietyRepository societies;
	@Autowired MembershipRepository memberships;
	@Autowired RoleRepository roles;
	@Autowired RoleAssignmentRepository assignments;
	@Autowired MembershipApplicationRepository applications;
	@Autowired CredentialVerificationResultRepository verifications;
	@Autowired ActivityDataSeeder activityDataSeeder;
	@Autowired MembershipHistory membershipHistory;
	@Autowired EntityManager entityManager;
	@Autowired JdbcTemplate jdbc;

	@Test
	void countsEveryRecordLinkedToAlice() {
		seed();
		User alice = users.findByEmail("alice.student@example.test").orElseThrow();

		MyDataResponse data = service.forUser(alice.getId());

		assertThat(data.account().email()).isEqualTo("alice.student@example.test");
		assertThat(data.account().studentIdentifier()).isEqualTo("z0000001");
		assertThat(counts(data)).containsAllEntriesOf(Map.of(
				Kind.MEMBERSHIPS, 1L,
				Kind.MEMBERSHIP_TERMS, 1L,
				Kind.MEMBERSHIP_APPLICATIONS, 1L,
				Kind.MEMBERSHIP_RENEWALS, 0L,
				Kind.SOCIETY_REQUESTS, 0L,
				Kind.EVENT_REGISTRATIONS, 1L,
				Kind.EVENT_ATTENDANCE, 1L,
				Kind.VOTE_PARTICIPATIONS, 1L,
				// Her application check, her Chess Social check-in and her Chess vote check
				Kind.CREDENTIAL_RESULTS, 3L));
		assertThat(counts(data).get(Kind.CREDENTIAL_CHECK_LOG)).isEqualTo(jdbc.queryForObject(
				"select count(*) from credential_check_log where user_id = ?", Long.class, alice.getId()));
		assertThat(data.roles()).extracting(MyDataResponse.Role::role).containsExactly(RoleName.STUDENT);
	}

	@Test
	void listsEmmasSocietyRoleAlongsideHerStudentRole() {
		seed();
		User emma = users.findByEmail("emma.executive@example.test").orElseThrow();

		assertThat(service.forUser(emma.getId()).roles()).containsExactly(
				new MyDataResponse.Role(RoleName.EXECUTIVE, "Chess Society", "President"),
				new MyDataResponse.Role(RoleName.STUDENT, null, null));
	}

	@Test
	void aNewAccountHasNoEmailAndNoRecords() {
		User fresh = users.save(User.forStudentId("z7654321"));

		MyDataResponse data = service.forUser(fresh.getId());

		assertThat(data.account().email()).isNull();
		assertThat(data.account().studentIdentifier()).isEqualTo("z7654321");
		assertThat(data.records()).extracting(MyDataResponse.Records::kind).containsExactly(Kind.values());
		assertThat(data.records()).allSatisfy(records -> assertThat(records.count()).isZero());
	}

	private static Map<Kind, Long> counts(MyDataResponse data) {
		return data.records().stream()
				.collect(Collectors.toMap(MyDataResponse.Records::kind, MyDataResponse.Records::count));
	}

	private void seed() {
		// The test transaction rolls back every fixture write afterwards.
		new DataSeeder(users, societies, memberships, roles, assignments, applications, verifications,
				activityDataSeeder, membershipHistory, java.time.Clock.fixed(Instant.parse("2026-11-04T00:00:00Z"), java.time.ZoneOffset.UTC))
				.run(new DefaultApplicationArguments(new String[0]));
		entityManager.flush();
		entityManager.clear();
	}
}
