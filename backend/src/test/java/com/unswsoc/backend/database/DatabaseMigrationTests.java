package com.unswsoc.backend.database;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

// Catalog checks hold a separate connection while Flyway acquires its migration connections.
@SpringBootTest(properties = {"app.seed.enabled=false", "spring.datasource.hikari.maximum-pool-size=6"})
class DatabaseMigrationTests {

	@Autowired
	private DataSource dataSource;
	@Autowired
	private Environment environment;

	@Test
	void freshDatabaseMigratesThenValidatesWithoutHibernateSchemaWrites() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			Flyway flyway = flyway(schema);
			LegacySchemaAdoption.migrate(flyway, false);
			assertEquals(migrationCount(), count(connection, "SELECT count(*) FROM flyway_schema_history WHERE success"));
			assertEquals(22, count(connection, "SELECT count(*) FROM information_schema.tables WHERE table_schema = '"
					+ schema + "' AND table_name <> 'flyway_schema_history'"));
			assertEquals(0, count(connection, "SELECT count(*) FROM users"));
			assertCurrentPendingIndex(connection);
			validateWithHibernate(schema);
			assertEquals("validate", environment.getProperty("spring.jpa.hibernate.ddl-auto"));
			LegacySchemaAdoption.migrate(flyway, false);
			assertEquals(migrationCount(), count(connection, "SELECT count(*) FROM flyway_schema_history WHERE success"));
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"7", "9", "12"})
	void establishedDatabaseUpgradePreservesMembershipsAndReservesLegacyCredentialReferences(
			String appliedVersion) throws Exception {
		withIsolatedSchema((schema, connection) -> {
			Flyway upgrade = flyway(schema);
			Flyway.configure().configuration(upgrade.getConfiguration()).target(appliedVersion).load().migrate();
			assertEquals(appliedVersion, upgrade.info().current().getVersion().toString());
			assertFalse(upgrade.getConfiguration().isOutOfOrder());
			assertTrue(upgrade.getConfiguration().isValidateOnMigrate());
			UUID first = UUID.randomUUID();
			UUID second = UUID.randomUUID();
			UUID society = UUID.randomUUID();
			UUID originalMembership = UUID.randomUUID();
			UUID secondMembership = UUID.randomUUID();
			execute(connection, studentAccount(first, "renewal-upgrade-first@example.test", null));
			execute(connection, studentAccount(second, "renewal-upgrade-second@example.test", "z7654321"));
			execute(connection, "INSERT INTO societies(id,slug,name,description,status,created_at,updated_at) VALUES ('"
					+ society + "','renewal-upgrade','Renewal upgrade','Keep','APPROVED',now(),now())");
			for (UUID[] values : new UUID[][] {{originalMembership, first}, {secondMembership, second}}) {
				execute(connection, "INSERT INTO memberships(id,user_id,society_id,status,joined_at,expires_at) VALUES ('"
						+ values[0] + "','" + values[1] + "','" + society + "','ACTIVE',now()-interval '90 days',now()+interval '10 days')");
			}
			if (!"7".equals(appliedVersion)) {
				execute(connection, "UPDATE memberships SET status='REVOKED',revoked_at=now(),revoked_by_id='"
						+ first + "',revocation_reason='Existing membership revocation' WHERE id='" + secondMembership + "'");
				execute(connection, "UPDATE societies SET status='SUSPENDED',suspended_at=now(),"
						+ "suspension_reason='Existing society suspension' WHERE id='" + society + "'");
			}
			String membershipFingerprintSql = "SELECT md5(string_agg(to_jsonb(m)::text,'' ORDER BY id)) FROM "
					+ "(SELECT " + preUpgradeColumns(connection, "memberships") + " FROM memberships) m";
			String before;
			try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(membershipFingerprintSql)) {
				result.next();
				before = result.getString(1);
			}
			String usersBefore = userRowsFingerprint(connection);
			String societyFingerprintSql = "SELECT md5(to_jsonb(s)::text) FROM (SELECT "
					+ preUpgradeColumns(connection, "societies") + " FROM societies) s WHERE id='" + society + "'";
			String societyBefore;
			try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(societyFingerprintSql)) {
				result.next();
				societyBefore = result.getString(1);
			}
			LegacySchemaAdoption.migrate(upgrade, false);
			assertDoesNotThrow(upgrade::validate);
			// Fully migrated, whichever migration is now the latest; V13 itself is checked on the next line
			assertEquals(0, upgrade.info().pending().length);
			assertEquals(1, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE version='13' AND success "
					+ "AND installed_rank > (SELECT installed_rank FROM flyway_schema_history WHERE version='" + appliedVersion + "')"));
			assertEquals(usersBefore, userRowsFingerprint(connection));
			try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(societyFingerprintSql)) {
				result.next();
				assertEquals(societyBefore, result.getString(1));
			}
			try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(membershipFingerprintSql)) {
				result.next();
				assertEquals(before, result.getString(1));
			}
			assertEquals(2, count(connection, "SELECT count(*) FROM memberships WHERE credential_reference IS NULL "
					+ "AND current_issuance_id IS NULL AND credential_activated_at IS NULL AND credential_generation=0"));
			assertEquals(1, count(connection, "SELECT count(*) FROM memberships WHERE COALESCE(credential_reference,id)='" + originalMembership
					+ "' AND user_id='" + first + "' AND society_id='" + society + "' AND status='ACTIVE'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM societies WHERE renewal_enabled "
					+ "AND renewal_approval_required AND renewal_window_days=30"));
			assertEquals("23505", assertThrows(SQLException.class, () -> execute(connection,
					"UPDATE memberships SET credential_reference='" + originalMembership + "' WHERE id='"
							+ secondMembership + "'")).getSQLState());
			validateWithHibernate(schema);
		});
	}

	@Test
	void versionTwoUpgradeAddsOrderedLinksWithoutChangingExistingSocietyData() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
					.locations("classpath:db/migration").target("2").load().migrate();
			UUID society = UUID.randomUUID();
			execute(connection, "INSERT INTO societies(id,slug,name,description,category,status,created_at,updated_at) "
					+ "VALUES ('" + society + "','existing-profile','Existing society','Keep this description',"
					+ "'CULTURAL','APPROVED',now(),now())");
			String before;
			try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(
					"SELECT to_jsonb(s)::text FROM societies s WHERE id = '" + society + "'")) {
				result.next();
				before = result.getString(1);
			}
			LegacySchemaAdoption.migrate(flyway(schema), false);
			assertEquals(migrationCount(), count(connection, "SELECT count(*) FROM flyway_schema_history WHERE success"));
			assertEquals(0, count(connection, "SELECT count(*) FROM society_links"));
			// Later migrations may add columns to societies; every value that was already there must be unchanged
			try (PreparedStatement statement = connection.prepareStatement(
					"SELECT to_jsonb(s) @> ?::jsonb FROM societies s WHERE id = ?")) {
				statement.setString(1, before);
				statement.setObject(2, society);
				try (ResultSet result = statement.executeQuery()) {
					result.next();
					assertTrue(result.getBoolean(1));
				}
			}
			execute(connection, "INSERT INTO society_links(society_id,position,label,url) VALUES ('"
					+ society + "',0,'Website','https://example.test')");
			assertEquals("23505", assertThrows(SQLException.class, () -> execute(connection,
					"INSERT INTO society_links(society_id,position,label,url) VALUES ('" + society
							+ "',0,'Duplicate','https://duplicate.example.test')")).getSQLState());
			assertEquals("23503", assertThrows(SQLException.class, () -> execute(connection,
					"INSERT INTO society_links(society_id,position,label,url) VALUES ('" + UUID.randomUUID()
							+ "',0,'Missing society','https://example.test')")).getSQLState());
			assertEquals("23514", assertThrows(SQLException.class, () -> execute(connection,
					"INSERT INTO society_links(society_id,position,label,url) VALUES ('" + society
							+ "',5,'Sixth link','https://example.test')")).getSQLState());
			validateWithHibernate(schema);
		});
	}

	@Test
	void revocationRecordMigrationKeepsExistingRevokedRowsAndRefusesAnInconsistentRecord() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
					.locations("classpath:db/migration").target("3").load().migrate();
			UUID member = UUID.randomUUID();
			UUID executive = UUID.randomUUID();
			UUID society = UUID.randomUUID();
			UUID membership = UUID.randomUUID();
			execute(connection, "INSERT INTO users(id,display_name,email,status,created_at,updated_at) VALUES ('"
					+ member + "','Member','member@revoke.test','ACTIVE',now(),now()), ('"
					+ executive + "','Executive','exec@revoke.test','ACTIVE',now(),now())");
			execute(connection, "INSERT INTO societies(id,slug,name,description,status,created_at,updated_at) VALUES ('"
					+ society + "','revoke-society','Revoke society','About','APPROVED',now(),now())");
			// Revoked before the record existed, so it has none
			execute(connection, "INSERT INTO memberships(id,user_id,society_id,status,joined_at) VALUES ('"
					+ membership + "','" + member + "','" + society + "','REVOKED',now())");

			LegacySchemaAdoption.migrate(flyway(schema), false);

			assertEquals(1, count(connection, "SELECT count(*) FROM memberships WHERE id = '" + membership
					+ "' AND status = 'REVOKED' AND revoked_at IS NULL AND revoked_by_id IS NULL"));
			String row = "UPDATE memberships SET %s WHERE id = '" + membership + "'";
			// Who without when, a reason without when, and a blank reason are all refused
			for (String inconsistent : new String[] {"revoked_by_id = '" + executive + "'",
					"revocation_reason = 'No date'", "revoked_at = now(), revoked_by_id = '" + executive
					+ "', revocation_reason = '   '", "revoked_at = now(), revoked_by_id = '" + executive
					+ "', revocation_reason = E'\\t\\n '"}) {
				assertEquals("23514", assertThrows(SQLException.class,
						() -> execute(connection, row.formatted(inconsistent))).getSQLState(), inconsistent);
			}
			assertDoesNotThrow(() -> execute(connection, row.formatted("revoked_at = now(), revoked_by_id = '"
					+ executive + "', revocation_reason = 'Removed'")));
			// A record on a membership that is no longer revoked is refused too
			assertEquals("23514", assertThrows(SQLException.class, () -> execute(connection, row.formatted(
					"status = 'ACTIVE'"))).getSQLState());
			assertEquals("23503", assertThrows(SQLException.class, () -> execute(connection, row.formatted(
					"revoked_by_id = '" + UUID.randomUUID() + "'"))).getSQLState());
			validateWithHibernate(schema);
		});
	}

	@Test
	void legacyUpgradePreservesRowsAndIdsAndAllowsReapplication() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			UUID applicant = UUID.randomUUID();
			UUID reviewer = UUID.randomUUID();
			UUID society = UUID.randomUUID();
			UUID application = UUID.randomUUID();
			execute(connection, "INSERT INTO users(id,display_name,email,status,created_at,updated_at) VALUES ('"
					+ applicant + "','Existing student','legacy.student@example.test','ACTIVE',now(),now()), ('"
					+ reviewer + "','Existing executive','legacy.executive@example.test','ACTIVE',now(),now())");
			execute(connection, "INSERT INTO societies(id,slug,name,description,status,created_at,updated_at) VALUES ('"
					+ society + "','legacy-chess','Existing chess','Existing description','APPROVED',now(),now())");
			execute(connection, "INSERT INTO roles(name) VALUES ('STUDENT'),('EXECUTIVE'),('ADMIN')");
			execute(connection, "INSERT INTO role_assignments(id,user_id,role_name,society_id) VALUES ('"
					+ UUID.randomUUID() + "','" + reviewer + "','EXECUTIVE','" + society + "')");
			execute(connection, "INSERT INTO memberships(id,user_id,society_id,status,joined_at) VALUES ('"
					+ UUID.randomUUID() + "','" + reviewer + "','" + society + "','ACTIVE',now())");
			execute(connection, "INSERT INTO membership_applications(id,applicant_id,society_id,status,applied_at,"
					+ "reviewed_at,reviewed_by_id) VALUES ('" + application + "','" + applicant + "','" + society
					+ "','REJECTED',now(),now(),'" + reviewer + "')");
			Flyway flyway = flyway(schema);
			assertThrows(IllegalStateException.class, () -> LegacySchemaAdoption.migrate(flyway, false));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
			LegacySchemaAdoption.migrate(flyway, true);
			assertEquals(2, count(connection, "SELECT count(*) FROM users"));
			assertEquals(1, count(connection, "SELECT count(*) FROM societies WHERE id = '" + society + "'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM memberships"));
			assertEquals(1, count(connection, "SELECT count(*) FROM role_assignments WHERE user_id = '" + reviewer + "'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM membership_applications WHERE id = '" + application + "'"));
			assertDoesNotThrow(() -> execute(connection, pendingApplication(applicant, society)));
			SQLException duplicate = assertThrows(SQLException.class,
					() -> execute(connection, pendingApplication(applicant, society)));
			assertEquals("23505", duplicate.getSQLState());
			assertDoesNotThrow(() -> execute(connection, "UPDATE societies SET status = 'REJECTED' WHERE id = '" + society + "'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE type = 'BASELINE' AND version = '1'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE type = 'SQL' AND version = '2' AND success"));
			assertEquals(1, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE type = 'SQL' AND version = '3' AND success"));
			assertEquals(1, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE type = 'SQL' AND version = '4' AND success"));
			assertEquals(1, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE type = 'SQL' AND version = '9' AND success"));
			assertEquals(0, count(connection, "SELECT count(*) FROM society_links"));
			assertCurrentPendingIndex(connection);
			validateWithHibernate(schema);
			LegacySchemaAdoption.migrate(flyway, false);
			assertEquals(migrationCount(), count(connection, "SELECT count(*) FROM flyway_schema_history"));
		});
	}

	@Test
	void voteCutoffMigrationBackfillsExistingVotesFromTheirOpeningTime() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			Flyway.configure().configuration(flyway(schema).getConfiguration()).target("2").load().migrate();
			UUID society = UUID.randomUUID();
			UUID vote = UUID.randomUUID();
			execute(connection, "INSERT INTO societies(id,slug,name,description,status,created_at,updated_at) VALUES ('"
					+ society + "','upgrade-chess','Upgrade chess','Existing description','APPROVED',now(),now())");
			execute(connection, "INSERT INTO votes(id,slug,society_id,title,description,opens_at,closes_at,status) VALUES ('"
					+ vote + "','upgrade-chess-agm','" + society + "','AGM','','2026-10-01T09:00:00Z','2026-10-08T09:00:00Z',"
					+ "'OPEN')");

			LegacySchemaAdoption.migrate(flyway(schema), false);

			assertEquals(1, count(connection, "SELECT count(*) FROM votes WHERE id = '" + vote
					+ "' AND eligibility_cutoff = opens_at"));
			SQLException missing = assertThrows(SQLException.class, () -> execute(connection,
					"INSERT INTO votes(id,slug,society_id,title,description,opens_at,closes_at,status) VALUES ('"
							+ UUID.randomUUID() + "','upgrade-chess-new','" + society + "','New','',now(),"
							+ "now() + interval '1 day','OPEN')"));
			assertEquals("23502", missing.getSQLState());
			SQLException late = assertThrows(SQLException.class, () -> execute(connection,
					"INSERT INTO votes(id,slug,society_id,title,description,opens_at,closes_at,eligibility_cutoff,status) "
							+ "VALUES ('" + UUID.randomUUID() + "','upgrade-chess-late','" + society + "','Late','',now(),"
							+ "now() + interval '1 day',now() + interval '1 hour','OPEN')"));
			assertEquals("23514", late.getSQLState());
			validateWithHibernate(schema);
		});
	}

	@Test
	void versionThreeUpgradePreservesExactIdentifiersAndNullableUniqueIndex() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			Flyway.configure().configuration(flyway(schema).getConfiguration()).target("3").load().migrate();
			execute(connection, studentAccount(UUID.randomUUID(), "lower@example.test", "z1234567"));
			execute(connection, studentAccount(UUID.randomUUID(), "upper@example.test", "Z1234567"));
			execute(connection, studentAccount(UUID.randomUUID(), "null-one@example.test", null));
			execute(connection, studentAccount(UUID.randomUUID(), "null-two@example.test", null));
			String rows = userRowsFingerprint(connection);
			String index;
			try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(
					"SELECT pg_get_indexdef('uk_user_student_id'::regclass)")) {
				result.next();
				index = result.getString(1);
			}

			LegacySchemaAdoption.migrate(flyway(schema), false);

			assertEquals(rows, userRowsFingerprint(connection));
			try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(
					"SELECT pg_get_indexdef('uk_user_student_id'::regclass)")) {
				result.next();
				assertEquals(index, result.getString(1));
			}
			assertEquals(128, count(connection, "SELECT character_maximum_length FROM information_schema.columns "
					+ "WHERE table_schema = '" + schema + "' AND table_name = 'users' AND column_name = 'student_id'"));
			execute(connection, studentAccount(UUID.randomUUID(), "opaque@example.test", "opaque_" + "Ab9".repeat(12) + "X"));
			execute(connection, studentAccount(UUID.randomUUID(), "maximum@example.test", "x".repeat(128)));
			assertEquals("23505", assertThrows(SQLException.class, () -> execute(connection,
					studentAccount(UUID.randomUUID(), "duplicate@example.test", "z1234567"))).getSQLState());
			assertEquals("22001", assertThrows(SQLException.class, () -> execute(connection,
					studentAccount(UUID.randomUUID(), "too-long@example.test", "x".repeat(129)))).getSQLState());
			validateWithHibernate(schema);
		});
	}


	@Test
	void founderUpgradePreservesApplicationJobsAndEnforcesOneApprovalSource() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			Flyway.configure().configuration(flyway(schema).getConfiguration()).target("10").load().migrate();
			UUID holder = UUID.randomUUID();
			UUID admin = UUID.randomUUID();
			UUID society = UUID.randomUUID();
			UUID membership = UUID.randomUUID();
			UUID application = UUID.randomUUID();
			UUID oldJob = UUID.randomUUID();
			execute(connection, "INSERT INTO users(id,display_name,email,status,created_at,updated_at) VALUES ('"
					+ holder + "','Holder','holder@founder-migration.test','ACTIVE',now(),now()), ('"
					+ admin + "','Admin','admin@founder-migration.test','ACTIVE',now(),now())");
			execute(connection, "INSERT INTO societies(id,slug,name,description,status,requested_by_id,reviewed_by_id,created_at,updated_at) "
					+ "VALUES ('" + society + "','founder-upgrade','Founder Club','About','APPROVED','" + holder
					+ "','" + admin + "',now(),now())");
			execute(connection, "INSERT INTO memberships(id,user_id,society_id,status,joined_at,expires_at) VALUES ('"
					+ membership + "','" + holder + "','" + society + "','ACTIVE','2026-10-01Z','2027-01-01Z')");
			execute(connection, "INSERT INTO membership_applications(id,applicant_id,society_id,status,applied_at,reviewed_at,reviewed_by_id) "
					+ "VALUES ('" + application + "','" + holder + "','" + society
					+ "','APPROVED','2026-10-01Z','2026-10-01Z','" + admin + "')");
			execute(connection, "INSERT INTO membership_issuance_jobs(id,application_id,membership_id,status,queued_at,valid_from,valid_until) "
					+ "VALUES ('" + oldJob + "','" + application + "','" + membership
					+ "','WAITING_FOR_HOLDER','2026-10-01Z','2026-10-01Z','2027-01-01Z')");

			LegacySchemaAdoption.migrate(flyway(schema), false);

			assertEquals(1, count(connection, "SELECT count(*) FROM membership_issuance_jobs WHERE id = '" + oldJob
					+ "' AND application_id = '" + application + "' AND membership_id = '" + membership
					+ "' AND society_approval_id IS NULL AND status = 'WAITING_FOR_HOLDER' "
					+ "AND valid_from = '2026-10-01Z' AND valid_until = '2027-01-01Z'"));
			execute(connection, "INSERT INTO membership_issuance_jobs(id,society_approval_id,membership_id,status,queued_at,valid_from,valid_until) "
					+ "VALUES ('" + UUID.randomUUID() + "','" + society + "','" + membership
					+ "','WAITING_FOR_HOLDER','2026-10-01Z','2026-10-01Z','2027-01-01Z')");
			SQLException duplicateFounder = assertThrows(SQLException.class, () -> execute(connection,
					"INSERT INTO membership_issuance_jobs(id,society_approval_id,membership_id,status,queued_at,valid_from,valid_until) "
							+ "SELECT '" + UUID.randomUUID() + "',society_approval_id,membership_id,status,queued_at,valid_from,valid_until "
							+ "FROM membership_issuance_jobs WHERE society_approval_id = '" + society + "'"));
			assertEquals("23505", duplicateFounder.getSQLState());
			SQLException missingSource = assertThrows(SQLException.class, () -> execute(connection,
					"UPDATE membership_issuance_jobs SET application_id = NULL WHERE id = '" + oldJob + "'"));
			assertEquals("23514", missingSource.getSQLState());
			SQLException twoSources = assertThrows(SQLException.class, () -> execute(connection,
					"UPDATE membership_issuance_jobs SET society_approval_id = '" + society + "' WHERE id = '" + oldJob + "'"));
			assertEquals("23514", twoSources.getSQLState());
			validateWithHibernate(schema);
		});
	}

	@Test
	void versionFiveUpgradeSeparatesParticipationFromChoicesWithoutLosingVotes() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			Flyway.configure().configuration(flyway(schema).getConfiguration()).target("5").load().migrate();
			UUID firstUser = UUID.randomUUID();
			UUID secondUser = UUID.randomUUID();
			UUID society = UUID.randomUUID();
			UUID firstVote = UUID.randomUUID();
			UUID secondVote = UUID.randomUUID();
			UUID firstOption = UUID.randomUUID();
			UUID unusedOption = UUID.randomUUID();
			UUID secondVoteOption = UUID.randomUUID();
			UUID proof = UUID.randomUUID();
			UUID firstBallot = UUID.randomUUID();
			UUID secondBallot = UUID.randomUUID();
			UUID thirdBallot = UUID.randomUUID();
			execute(connection, studentAccount(firstUser, "first-voter@example.test", "z1000001"));
			execute(connection, studentAccount(secondUser, "second-voter@example.test", "z1000002"));
			execute(connection, "INSERT INTO societies(id,slug,name,description,status,created_at,updated_at) VALUES ('"
					+ society + "','private-ballot-upgrade','Private ballot upgrade','','APPROVED',now(),now())");
			execute(connection, "INSERT INTO votes(id,slug,society_id,title,description,opens_at,closes_at,eligibility_cutoff,status) VALUES ('"
					+ firstVote + "','first-upgrade-vote','" + society + "','First vote','','2026-11-01Z','2026-11-08Z','2026-11-01Z','CLOSED'), ('"
					+ secondVote + "','second-upgrade-vote','" + society + "','Second vote','','2026-11-01Z','2026-11-08Z','2026-11-01Z','CLOSED')");
			execute(connection, "INSERT INTO vote_options(id,vote_id,label,position) VALUES ('" + firstOption
					+ "','" + firstVote + "','First choice',1), ('" + unusedOption + "','" + firstVote
					+ "','Unused choice',2), ('" + secondVoteOption + "','" + secondVote + "','Other vote choice',1)");
			execute(connection, "INSERT INTO credential_verification_results(id,user_id,verification_purpose,verification_status,verified_at) VALUES ('"
					+ proof + "','" + firstUser + "','VOTING_ELIGIBILITY','VALID','2026-11-04T02:00:00Z')");
			execute(connection, "INSERT INTO vote_ballots(id,vote_id,option_id,user_id,verification_result_id,cast_at) VALUES ('"
					+ firstBallot + "','" + firstVote + "','" + firstOption + "','" + firstUser + "','" + proof
					+ "','2026-11-04T02:00:01.123456Z'), ('" + secondBallot + "','" + firstVote + "','" + firstOption
					+ "','" + secondUser + "',NULL,'2026-11-04T02:00:02.234567Z'), ('" + thirdBallot + "','"
					+ secondVote + "','" + secondVoteOption + "','" + firstUser + "','" + proof + "','2026-11-04T02:00:03.345678Z')");

			long originalRelation;
			long originalHeap;
			try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(
					"SELECT 'vote_ballots'::regclass::oid, pg_relation_filenode('vote_ballots'::regclass)")) {
				assertTrue(result.next());
				originalRelation = result.getLong(1);
				originalHeap = result.getLong(2);
			}

			LegacySchemaAdoption.migrate(flyway(schema), false);
			try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(
					"SELECT 'vote_ballots'::regclass::oid, pg_relation_filenode('vote_ballots'::regclass)")) {
				assertTrue(result.next());
				assertNotEquals(originalRelation, result.getLong(1));
				assertNotEquals(originalHeap, result.getLong(2));
			}

			assertEquals(3, count(connection, "SELECT count(*) FROM vote_ballots"));
			assertEquals(3, count(connection, "SELECT count(*) FROM vote_participations"));
			assertEquals(2, count(connection, "SELECT count(*) FROM vote_ballots WHERE vote_id = '" + firstVote
					+ "' AND option_id = '" + firstOption + "'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM vote_ballots WHERE vote_id = '" + secondVote
					+ "' AND option_id = '" + secondVoteOption + "'"));
			assertEquals(3, count(connection, "SELECT count(*) FROM vote_options WHERE (id = '" + firstOption
					+ "' AND vote_id = '" + firstVote + "' AND label = 'First choice' AND position = 1) OR (id = '"
					+ unusedOption + "' AND vote_id = '" + firstVote + "' AND label = 'Unused choice' AND position = 2) OR (id = '"
					+ secondVoteOption + "' AND vote_id = '" + secondVote + "' AND label = 'Other vote choice' AND position = 1)"));
			assertEquals(1, count(connection, "SELECT count(*) FROM vote_participations WHERE vote_id = '" + firstVote
					+ "' AND user_id = '" + firstUser + "' AND verification_result_id = '" + proof
					+ "'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM vote_participations WHERE vote_id = '" + firstVote
					+ "' AND user_id = '" + secondUser + "' AND verification_result_id IS NULL"));
			assertEquals(1, count(connection, "SELECT count(*) FROM vote_participations WHERE vote_id = '" + secondVote
					+ "' AND user_id = '" + firstUser + "' AND verification_result_id = '" + proof
					+ "'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM credential_verification_results WHERE id = '" + proof
					+ "' AND user_id = '" + firstUser + "' AND verification_purpose = 'VOTING_ELIGIBILITY' "
					+ "AND verification_status = 'VALID' AND verified_at = '2026-11-04T02:00:00Z'"));
			String oldIds = "('" + firstBallot + "','" + secondBallot + "','" + thirdBallot + "')";
			assertEquals(0, count(connection, "SELECT count(*) FROM vote_ballots WHERE id IN " + oldIds));
			assertEquals(0, count(connection, "SELECT count(*) FROM vote_participations WHERE id IN " + oldIds));
			assertEquals(0, count(connection, "SELECT count(*) FROM vote_ballots ballot JOIN vote_participations participation ON ballot.id = participation.id"));
			assertEquals(3, count(connection, "SELECT count(*) FROM information_schema.columns WHERE table_schema = '"
					+ schema + "' AND table_name = 'vote_ballots'"));
			assertEquals(0, count(connection, "SELECT count(*) FROM information_schema.columns WHERE table_schema = '"
					+ schema + "' AND table_name = 'vote_ballots' AND column_name NOT IN ('id','vote_id','option_id')"));
			assertEquals(4, count(connection, "SELECT count(*) FROM information_schema.columns WHERE table_schema = '"
					+ schema + "' AND table_name = 'vote_participations'"));
			assertEquals(0, count(connection, "SELECT count(*) FROM information_schema.columns WHERE table_schema = '"
					+ schema + "' AND table_name = 'vote_participations' AND column_name NOT IN ('id','vote_id','user_id','verification_result_id')"));
			assertEquals(0, count(connection, "SELECT count(*) FROM information_schema.columns WHERE table_schema = '"
					+ schema + "' AND table_name IN ('vote_ballots','vote_participations') "
					+ "AND data_type IN ('timestamp with time zone','timestamp without time zone')"));
			assertEquals(1, count(connection, "SELECT count(*) FROM pg_constraint WHERE conrelid = 'vote_ballots'::regclass "
					+ "AND contype = 'p' AND conname = 'vote_ballots_pkey'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM pg_constraint WHERE conrelid = 'vote_ballots'::regclass "
					+ "AND contype = 'f' AND conname = 'fk_vote_ballot_option'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM pg_indexes WHERE schemaname = '" + schema
					+ "' AND tablename = 'vote_ballots' AND indexname = 'idx_vote_ballot_vote_option' "
					+ "AND indexdef LIKE 'CREATE INDEX % USING btree (vote_id, option_id)'"));
			String participation = "INSERT INTO vote_participations(id,vote_id,user_id,verification_result_id) VALUES ('%s','%s','%s',%s)";
			assertEquals("23505", assertThrows(SQLException.class, () -> execute(connection, participation.formatted(
					UUID.randomUUID(), firstVote, firstUser, "NULL"))).getSQLState());
			assertEquals("23503", assertThrows(SQLException.class, () -> execute(connection, participation.formatted(
					UUID.randomUUID(), UUID.randomUUID(), secondUser, "NULL"))).getSQLState());
			assertEquals("23503", assertThrows(SQLException.class, () -> execute(connection, participation.formatted(
					UUID.randomUUID(), secondVote, UUID.randomUUID(), "NULL"))).getSQLState());
			assertEquals("23503", assertThrows(SQLException.class, () -> execute(connection, participation.formatted(
					UUID.randomUUID(), secondVote, secondUser, "'" + UUID.randomUUID() + "'"))).getSQLState());
			assertEquals("23502", assertThrows(SQLException.class, () -> execute(connection,
					"INSERT INTO vote_participations(id,vote_id,user_id) VALUES ('" + UUID.randomUUID() + "','"
							+ secondVote + "',NULL)")).getSQLState());
			assertEquals("23505", assertThrows(SQLException.class, () -> execute(connection,
					"INSERT INTO vote_ballots(id,vote_id,option_id) SELECT id,vote_id,option_id FROM vote_ballots LIMIT 1")).getSQLState());
			assertEquals("23503", assertThrows(SQLException.class, () -> execute(connection,
					"INSERT INTO vote_ballots(id,vote_id,option_id) VALUES ('" + UUID.randomUUID() + "','" + firstVote
							+ "','" + secondVoteOption + "')")).getSQLState());
			validateWithHibernate(schema);
		});
	}

	@Test
	void eventManagementMigrationGivesExistingEventsACapacityAndEligibility() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			// Everything before the events migration V15, with an event already saved. Flyway needs a target that
			// exists, so it is the latest migration below 15 at the time, whichever others have merged by then.
			Flyway.configure().configuration(flyway(schema).getConfiguration())
					.target(Integer.toString(latestMigrationBefore(15))).load().migrate();
			UUID society = UUID.randomUUID();
			UUID event = UUID.randomUUID();
			execute(connection, "INSERT INTO societies(id,slug,name,description,status,created_at,updated_at) VALUES ('"
					+ society + "','upgrade-robotics','Upgrade robotics','Existing description','APPROVED',now(),now())");
			execute(connection, "INSERT INTO events(id,slug,society_id,title,description,location,starts_at,ends_at,status) "
					+ "VALUES ('" + event + "','upgrade-build-night','" + society + "','Build night','','J17',"
					+ "'2026-10-16T07:00:00Z','2026-10-16T10:00:00Z','PUBLISHED')");

			LegacySchemaAdoption.migrate(flyway(schema), false);

			assertEquals(1, count(connection, "SELECT count(*) FROM events WHERE id = '" + event
					+ "' AND capacity = 50 AND eligibility = 'MEMBERS_ONLY' AND changed_at IS NULL"));
			String newEvent = "INSERT INTO events(id,slug,society_id,title,description,location,starts_at,ends_at,status,"
					+ "capacity,eligibility) VALUES ('%s','%s','" + society + "','New','','J17',now(),"
					+ "now() + interval '1 hour','PUBLISHED',%s,%s)";
			SQLException noPlaces = assertThrows(SQLException.class, () -> execute(connection,
					newEvent.formatted(UUID.randomUUID(), "upgrade-no-places", "0", "'ALL_STUDENTS'")));
			assertEquals("23514", noPlaces.getSQLState());
			SQLException unknownEligibility = assertThrows(SQLException.class, () -> execute(connection,
					newEvent.formatted(UUID.randomUUID(), "upgrade-everyone", "10", "'EVERYONE'")));
			assertEquals("23514", unknownEligibility.getSQLState());
			SQLException missingCapacity = assertThrows(SQLException.class, () -> execute(connection,
					newEvent.formatted(UUID.randomUUID(), "upgrade-missing", "NULL", "'ALL_STUDENTS'")));
			assertEquals("23502", missingCapacity.getSQLState());
			validateWithHibernate(schema);
		});
	}

	@Test
	void unknownTablesAreRefusedBeforeAnyBaselineIsWritten() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "CREATE TABLE unknown_customer_records(id UUID PRIMARY KEY)");
			IllegalStateException error = assertThrows(IllegalStateException.class,
					() -> LegacySchemaAdoption.migrate(flyway(schema), true));
			assertTrue(error.getMessage().contains("Legacy schema adoption refused"));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
		});
	}

	@Test
	void incompatibleColumnsAreRefusedBeforeAnyBaselineIsWritten() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "ALTER TABLE users ALTER COLUMN email TYPE VARCHAR(300)");
			assertThrows(IllegalStateException.class, () -> LegacySchemaAdoption.migrate(flyway(schema), true));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
		});
	}

	@ParameterizedTest
	@MethodSource("incompatibleStudentIdIndexes")
	void incompatibleStudentIdIndexesAreRefusedBeforeBaselineWithoutChangingRows(String definition) throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "ALTER TABLE users ADD COLUMN student_id VARCHAR(20)");
			execute(connection, studentAccount(UUID.randomUUID(), "first@example.test", "z1000001"));
			execute(connection, studentAccount(UUID.randomUUID(), "second@example.test", "z1000002"));
			execute(connection, definition);
			String before = userRowsFingerprint(connection);

			IllegalStateException error = assertThrows(IllegalStateException.class,
					() -> LegacySchemaAdoption.migrate(flyway(schema), true));

			assertTrue(error.getMessage().contains("Incompatible uk_user_student_id"));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
			assertEquals(before, userRowsFingerprint(connection));
		});
	}

	private static Stream<String> incompatibleStudentIdIndexes() {
		return Stream.of(
				"CREATE INDEX uk_user_student_id ON users(student_id)",
				"CREATE UNIQUE INDEX uk_user_student_id ON users(email)",
				"CREATE UNIQUE INDEX uk_user_student_id ON societies(slug)",
				"CREATE UNIQUE INDEX uk_user_student_id ON users(student_id,email)",
				"CREATE UNIQUE INDEX uk_user_student_id ON users(student_id) WHERE status = 'ACTIVE'",
				"CREATE UNIQUE INDEX uk_user_student_id ON users(lower(student_id))",
				"CREATE UNIQUE INDEX uk_user_student_id ON users(student_id) INCLUDE(email)",
				"CREATE UNIQUE INDEX uk_user_student_id ON users(student_id) NULLS NOT DISTINCT",
				"ALTER TABLE users ADD CONSTRAINT uk_user_student_id UNIQUE(student_id) DEFERRABLE INITIALLY DEFERRED",
				"CREATE SEQUENCE uk_user_student_id");
	}

	@Test
	void invalidStudentIdIndexIsRefusedBeforeBaselineWithoutChangingRows() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "ALTER TABLE users ADD COLUMN student_id VARCHAR(20)");
			execute(connection, studentAccount(UUID.randomUUID(), "first@example.test", "z1000001"));
			execute(connection, studentAccount(UUID.randomUUID(), "second@example.test", "z1000001"));
			// A failed concurrent build leaves the real PostgreSQL invalid-index state behind.
			SQLException duplicate = assertThrows(SQLException.class,
					() -> execute(connection, "CREATE UNIQUE INDEX CONCURRENTLY uk_user_student_id ON users(student_id)"));
			assertEquals("23505", duplicate.getSQLState());
			assertEquals(1, count(connection, "SELECT count(*) FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid "
					+ "WHERE i.indrelid = 'users'::regclass AND c.relname = 'uk_user_student_id' AND NOT i.indisvalid"));
			String before = userRowsFingerprint(connection);

			IllegalStateException error = assertThrows(IllegalStateException.class,
					() -> LegacySchemaAdoption.migrate(flyway(schema), true));

			assertTrue(error.getMessage().contains("Incompatible uk_user_student_id"));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
			assertEquals(before, userRowsFingerprint(connection));
		});
	}

	@Test
	void duplicateStudentIdsWithoutAnIndexAreRefusedBeforeBaselineWithoutChangingRows() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "ALTER TABLE users ADD COLUMN student_id VARCHAR(20)");
			execute(connection, studentAccount(UUID.randomUUID(), "first@example.test", "z1000001"));
			execute(connection, studentAccount(UUID.randomUUID(), "second@example.test", "z1000001"));
			String before = userRowsFingerprint(connection);

			IllegalStateException error = assertThrows(IllegalStateException.class,
					() -> LegacySchemaAdoption.migrate(flyway(schema), true));

			assertTrue(error.getMessage().contains("Duplicate users.student_id"));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
			assertEquals(before, userRowsFingerprint(connection));
		});
	}

	@ParameterizedTest
	@MethodSource("compatibleStudentIdSchemas")
	void supportedStudentIdSchemasAdoptAndPreventDuplicateAccounts(String preparation) throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			if (!preparation.isEmpty()) {
				execute(connection, preparation);
				execute(connection, studentAccount(UUID.randomUUID(), "existing@example.test", "z1000001"));
			}
			String before = userRowsFingerprint(connection);

			LegacySchemaAdoption.migrate(flyway(schema), true);

			assertEquals(1, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE type = 'BASELINE'"));
			// Missing columns legitimately change row JSON, so compare existing student rows only.
			if (!preparation.isEmpty()) {
				assertEquals(before, userRowsFingerprint(connection));
			}
			execute(connection, studentAccount(UUID.randomUUID(), "new@example.test", "z1000002"));
			SQLException duplicate = assertThrows(SQLException.class,
					() -> execute(connection, studentAccount(UUID.randomUUID(), "duplicate@example.test", "z1000002")));
			assertEquals("23505", duplicate.getSQLState());
			assertDoesNotThrow(() -> execute(connection, studentAccount(UUID.randomUUID(), "unlinked1@example.test", null)));
			assertDoesNotThrow(() -> execute(connection, studentAccount(UUID.randomUUID(), "unlinked2@example.test", null)));
		});
	}

	private static Stream<String> compatibleStudentIdSchemas() {
		return Stream.of("", "ALTER TABLE users ADD COLUMN student_id VARCHAR(20)",
				"ALTER TABLE users ADD COLUMN student_id VARCHAR(20); "
						+ "CREATE UNIQUE INDEX uk_user_student_id ON users(student_id)");
	}

	@Test
	void changedCheckRulesAreRefusedBeforeAnyBaselineIsWritten() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "ALTER TABLE events DROP CONSTRAINT ck_event_dates");
			execute(connection, "ALTER TABLE events ADD CHECK (ends_at >= starts_at)");
			assertThrows(IllegalStateException.class, () -> LegacySchemaAdoption.migrate(flyway(schema), true));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
		});
	}

	@ParameterizedTest
	@MethodSource("incompatibleUserStatusLiterals")
	void changedStatusLiteralsAreRefusedWithoutBaselineOrDataChanges(String values, String storedLiteral,
			String storedValue) throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "ALTER TABLE users DROP CONSTRAINT users_status_check");
			execute(connection, "ALTER TABLE users ADD CONSTRAINT legacy_user_status CHECK (status IN (" + values + "))");
			UUID user = UUID.randomUUID();
			execute(connection, "INSERT INTO users(id,display_name,email,status,created_at,updated_at) VALUES ('"
					+ user + "','Existing student','preserved@example.test'," + storedLiteral + ",now(),now())");
			SQLException incompatible = assertThrows(SQLException.class, () -> execute(connection,
					"INSERT INTO users(id,display_name,email,status,created_at,updated_at) VALUES ('" + UUID.randomUUID()
							+ "','Normal student','normal@example.test','ACTIVE',now(),now())"));
			assertEquals("23514", incompatible.getSQLState());
			IllegalStateException error = assertThrows(IllegalStateException.class,
					() -> LegacySchemaAdoption.migrate(flyway(schema), true));
			assertTrue(error.getMessage().contains("CHECK on users"));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
			assertEquals(1, count(connection, "SELECT count(*) FROM users WHERE id = '" + user + "'"));
			try (Statement statement = connection.createStatement();
					ResultSet result = statement.executeQuery("SELECT status FROM users WHERE id = '" + user + "'")) {
				assertTrue(result.next());
				assertEquals(storedValue, result.getString(1));
			}
		});
	}

	private static Stream<Arguments> incompatibleUserStatusLiterals() {
		return Stream.of(
				Arguments.of("'active','suspended'", "'active'", "active"),
				Arguments.of("'A C T I V E','SUSPENDED'", "'A C T I V E'", "A C T I V E"),
				Arguments.of("'AC\tTIVE','SUSPENDED'", "'AC\tTIVE'", "AC\tTIVE"),
				Arguments.of("'AC\nTIVE','SUSPENDED'", "'AC\nTIVE'", "AC\nTIVE"),
				Arguments.of("'ACTIVE::TEXT','SUSPENDED'", "'ACTIVE::TEXT'", "ACTIVE::TEXT"),
				Arguments.of("'\"ACTIVE\"','SUSPENDED'", "'\"ACTIVE\"'", "\"ACTIVE\""),
				Arguments.of("'ACT''IVE,::TEXT','SUSPENDED'", "'ACT''IVE,::TEXT'", "ACT'IVE,::TEXT"),
				Arguments.of("E'ACT\\'IVE,::TEXT','SUSPENDED'", "E'ACT\\'IVE,::TEXT'", "ACT'IVE,::TEXT"));
	}

	@Test
	void equivalentReorderedEnumLiteralsRemainSupported() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "ALTER TABLE users DROP CONSTRAINT users_status_check");
			execute(connection, "ALTER TABLE users ADD CONSTRAINT legacy_user_status CHECK (status IN ('SUSPENDED','ACTIVE'))");
			LegacySchemaAdoption.migrate(flyway(schema), true);
			assertEquals(1, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE type = 'BASELINE'"));
			assertDoesNotThrow(() -> execute(connection,
					"INSERT INTO users(id,display_name,email,status,created_at,updated_at) VALUES ('" + UUID.randomUUID()
							+ "','Supported student','supported@example.test','ACTIVE',now(),now())"));
		});
	}

	@Test
	void separateBallotForeignKeysCannotReplaceTheRequiredCompositeKey() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "ALTER TABLE vote_ballots DROP CONSTRAINT fk_vote_ballot_option");
			execute(connection, "ALTER TABLE vote_ballots ADD FOREIGN KEY(option_id) REFERENCES vote_options(id)");
			assertThrows(IllegalStateException.class, () -> LegacySchemaAdoption.migrate(flyway(schema), true));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
		});
	}

	@Test
	void additionalRoleIndexKeyCannotWeakenRoleScopeUniqueness() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "ALTER TABLE role_assignments ADD COLUMN title VARCHAR(50)");
			execute(connection, "DROP INDEX uk_role_assignment_scope");
			execute(connection, "CREATE UNIQUE INDEX uk_role_assignment_scope ON role_assignments "
					+ "(user_id, role_name, society_id, title) NULLS NOT DISTINCT");
			assertThrows(IllegalStateException.class, () -> LegacySchemaAdoption.migrate(flyway(schema), true));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
		});
	}

	@Test
	void partialRoleIndexCannotReplaceGlobalAndSocietyScopeUniqueness() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "DROP INDEX uk_role_assignment_scope");
			execute(connection, "CREATE UNIQUE INDEX uk_role_assignment_scope ON role_assignments "
					+ "(user_id, role_name, society_id) NULLS NOT DISTINCT WHERE role_name = 'EXECUTIVE'");
			assertThrows(IllegalStateException.class, () -> LegacySchemaAdoption.migrate(flyway(schema), true));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
		});
	}

	@Test
	void membershipTermsBackfillCurrentRunsAndCannotBeRewritten() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			Flyway.configure().configuration(flyway(schema).getConfiguration())
					.target(String.valueOf(latestMigrationBefore(16))).load().migrate();
			UUID society = UUID.randomUUID();
			UUID[] users = {UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()};
			for (int i = 0; i < users.length; i++) {
				execute(connection, studentAccount(users[i], "term-backfill-" + i + "@example.test", null));
			}
			execute(connection, "INSERT INTO societies(id,slug,name,description,status,created_at,updated_at) VALUES ('"
					+ society + "','term-backfill','Term backfill','Keep','APPROVED',now(),now())");
			UUID active = UUID.randomUUID();
			UUID revoked = UUID.randomUUID();
			UUID legacyRevoked = UUID.randomUUID();
			execute(connection, "INSERT INTO memberships(id,user_id,society_id,status,joined_at,expires_at) VALUES ('"
					+ active + "','" + users[0] + "','" + society + "','ACTIVE',now()-interval '90 days',"
					+ "now()+interval '10 days')");
			execute(connection, "INSERT INTO memberships(id,user_id,society_id,status,joined_at,expires_at,revoked_at,"
					+ "revoked_by_id,revocation_reason) VALUES ('" + revoked + "','" + users[1] + "','" + society
					+ "','REVOKED',now()-interval '90 days',now()+interval '10 days',now()-interval '1 day','"
					+ users[0] + "','Broke the rules')");
			// Revoked before revocations were recorded, so its end time is unknown
			execute(connection, "INSERT INTO memberships(id,user_id,society_id,status,joined_at,expires_at) VALUES ('"
					+ legacyRevoked + "','" + users[2] + "','" + society + "','REVOKED',now()-interval '90 days',"
					+ "now()+interval '10 days')");

			LegacySchemaAdoption.migrate(flyway(schema), false);

			// Each membership's current row becomes its current run
			assertEquals(3, count(connection, "SELECT count(*) FROM membership_terms t JOIN memberships m "
					+ "ON m.id = t.membership_id WHERE t.member_since = m.joined_at AND t.started_at = m.joined_at "
					+ "AND t.expires_at = m.expires_at AND t.user_id = m.user_id AND t.society_id = m.society_id"));
			assertEquals(1, count(connection, "SELECT count(*) FROM membership_terms WHERE membership_id = '"
					+ active + "' AND ended_at IS NULL"));
			assertEquals(1, count(connection, "SELECT count(*) FROM membership_terms t JOIN memberships m "
					+ "ON m.id = t.membership_id WHERE t.membership_id = '" + revoked + "' AND t.ended_at = m.revoked_at "
					+ "AND t.end_reason = 'REVOKED'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM membership_terms WHERE membership_id = '"
					+ legacyRevoked + "' AND ended_at IS NOT NULL AND end_reason = 'REVOKED'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM membership_history"));

			// History can't be rewritten: only an open term can be ended, and only once
			assertEquals("55000", assertThrows(SQLException.class, () -> execute(connection,
					"UPDATE membership_terms SET member_since = member_since - interval '1 day' WHERE membership_id = '"
							+ active + "'")).getSQLState());
			execute(connection, "UPDATE membership_terms SET ended_at = now(), end_reason = 'REVOKED' "
					+ "WHERE membership_id = '" + active + "'");
			assertEquals("55000", assertThrows(SQLException.class, () -> execute(connection,
					"UPDATE membership_terms SET ended_at = now() - interval '1 day' WHERE membership_id = '"
							+ active + "'")).getSQLState());
			assertEquals("55000", assertThrows(SQLException.class, () -> execute(connection,
					"DELETE FROM membership_terms WHERE membership_id = '" + revoked + "'")).getSQLState());
			assertEquals("55000", assertThrows(SQLException.class, () -> execute(connection,
					"TRUNCATE membership_terms")).getSQLState());

			// A term only goes with its membership
			execute(connection, "DELETE FROM memberships WHERE id = '" + revoked + "'");
			assertEquals(0, count(connection, "SELECT count(*) FROM membership_terms WHERE membership_id = '"
					+ revoked + "'"));
			validateWithHibernate(schema);
		});
	}

	@Test
	void regroupedBooleanCheckIsNotMistakenForKnownRoleScopeRule() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			createLegacySchema(connection);
			execute(connection, "ALTER TABLE role_assignments DROP CONSTRAINT ck_role_assignment_scope");
			execute(connection, "ALTER TABLE role_assignments ADD CONSTRAINT ck_role_assignment_scope CHECK "
					+ "(role_name = 'EXECUTIVE' AND (society_id IS NOT NULL OR role_name IN ('STUDENT','ADMIN')) "
					+ "AND society_id IS NULL)");
			assertThrows(IllegalStateException.class, () -> LegacySchemaAdoption.migrate(flyway(schema), true));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
		});
	}

	@Test
	void unknownNonemptyDatabaseIsNeverAutomaticallyBaselined() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			execute(connection, "CREATE TABLE unrelated_records(id UUID PRIMARY KEY)");
			assertThrows(IllegalStateException.class, () -> LegacySchemaAdoption.migrate(flyway(schema), false));
			assertFalse(tableExists(connection, schema, "flyway_schema_history"));
		});
	}

	/** Every versioned migration on the classpath, so adding one never means editing the expected totals. */
	/** The highest versioned migration on the classpath that comes before the given version. */
	private static int latestMigrationBefore(int version) throws java.io.IOException {
		int latest = 0;
		for (var resource : new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
				.getResources("classpath:db/migration/V*.sql")) {
			var match = java.util.regex.Pattern.compile("^V(\\d+)__").matcher(resource.getFilename());
			if (match.find()) {
				int found = Integer.parseInt(match.group(1));
				if (found < version && found > latest) {
					latest = found;
				}
			}
		}
		return latest;
	}

	private static int migrationCount() throws java.io.IOException {
		return new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
				.getResources("classpath:db/migration/V*.sql").length;
	}

	private void createLegacySchema(Connection connection) throws SQLException {
		ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V1__initial_schema.sql"));
		execute(connection, "DROP TABLE membership_issuance_jobs");
		execute(connection, "ALTER TABLE users DROP COLUMN student_id");
		execute(connection, "ALTER TABLE societies DROP COLUMN category, DROP COLUMN requested_by_id, "
				+ "DROP COLUMN reviewed_by_id, DROP COLUMN rejection_reason");
		execute(connection, "ALTER TABLE role_assignments DROP COLUMN title");
		execute(connection, "ALTER TABLE societies DROP CONSTRAINT ck_society_status");
		execute(connection, "ALTER TABLE societies ADD CONSTRAINT societies_status_check "
				+ "CHECK (status IN ('PENDING','APPROVED','SUSPENDED'))");
		execute(connection, "DROP INDEX uk_application_pending");
		execute(connection, "ALTER TABLE membership_applications ADD CONSTRAINT uk_application_applicant_society "
				+ "UNIQUE (applicant_id,society_id)");
	}

	private void validateWithHibernate(String schema) {
		LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
		factory.setDataSource(dataSource);
		factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
		factory.setPackagesToScan("com.unswsoc.backend.entity");
		factory.setPersistenceUnitName("migration-validation-" + schema);
		factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.default_schema", schema,
				"hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
		try {
			assertDoesNotThrow(factory::afterPropertiesSet);
		} finally {
			factory.destroy();
		}
	}

	private void assertCurrentPendingIndex(Connection connection) throws SQLException {
		try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(
				"SELECT indexdef FROM pg_indexes WHERE schemaname = current_schema() AND indexname = 'uk_application_pending'")) {
			assertTrue(result.next());
			assertTrue(result.getString(1).contains("UNIQUE INDEX"));
			assertTrue(result.getString(1).contains("WHERE"));
			assertTrue(result.getString(1).contains("PENDING"));
		}
		assertEquals(0, count(connection, "SELECT count(*) FROM pg_constraint WHERE conrelid = "
				+ "'membership_applications'::regclass AND conname = 'uk_application_applicant_society'"));
	}

	private Flyway flyway(String schema) {
		return Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
				.locations("classpath:db/migration").baselineOnMigrate(false).cleanDisabled(true).load();
	}

	private void withIsolatedSchema(SchemaTest test) throws Exception {
		// Random test-only schemas never touch application rows or the public schema.
		String schema = "migration_test_" + UUID.randomUUID().toString().replace("-", "");
		try (Connection connection = dataSource.getConnection()) {
			execute(connection, "CREATE SCHEMA " + schema);
			try {
				connection.setSchema(schema);
				test.run(schema, connection);
			} finally {
				connection.setSchema("public");
				execute(connection, "DROP SCHEMA " + schema + " CASCADE");
			}
		}
	}

	private static String pendingApplication(UUID applicant, UUID society) {
		return "INSERT INTO membership_applications(id,applicant_id,society_id,status,applied_at) VALUES ('"
				+ UUID.randomUUID() + "','" + applicant + "','" + society + "','PENDING',now())";
	}

	private static String studentAccount(UUID id, String email, String studentId) {
		String value = studentId == null ? "NULL" : "'" + studentId + "'";
		return "INSERT INTO users(id,display_name,email,student_id,status,created_at,updated_at) VALUES ('"
				+ id + "','Existing student','" + email + "'," + value + ",'ACTIVE',now(),now())";
	}

	private static String preUpgradeColumns(Connection connection, String table) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT string_agg(quote_ident(column_name),',' ORDER BY ordinal_position) FROM information_schema.columns "
						+ "WHERE table_schema=current_schema() AND table_name=?")) {
			statement.setString(1, table);
			try (ResultSet result = statement.executeQuery()) {
				result.next();
				return result.getString(1);
			}
		}
	}

	private static String userRowsFingerprint(Connection connection) throws SQLException {
		try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(
				"SELECT md5(string_agg(row_to_json(u)::text, '' ORDER BY id)) FROM users u")) {
			result.next();
			return result.getString(1);
		}
	}

	private static boolean tableExists(Connection connection, String schema, String table) throws SQLException {
		try (ResultSet result = connection.getMetaData().getTables(null, schema, table, new String[] {"TABLE"})) {
			return result.next();
		}
	}

	private static int count(Connection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
			result.next();
			return result.getInt(1);
		}
	}

	private static void execute(Connection connection, String sql) throws SQLException {
		try (Statement statement = connection.createStatement()) {
			statement.execute(sql);
		}
	}

	@FunctionalInterface
	private interface SchemaTest {
		void run(String schema, Connection connection) throws Exception;
	}
}
