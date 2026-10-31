package com.unswsoc.backend.database;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import javax.sql.DataSource;

import com.unswsoc.backend.vc.StudentId;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
			assertEquals(3, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE success"));
			assertEquals(14, count(connection, "SELECT count(*) FROM information_schema.tables WHERE table_schema = '"
					+ schema + "' AND table_name <> 'flyway_schema_history'"));
			assertEquals(0, count(connection, "SELECT count(*) FROM users"));
			assertCurrentPendingIndex(connection);
			validateWithHibernate(schema);
			assertEquals("validate", environment.getProperty("spring.jpa.hibernate.ddl-auto"));
			LegacySchemaAdoption.migrate(flyway, false);
			assertEquals(3, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE success"));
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
			assertCurrentPendingIndex(connection);
			validateWithHibernate(schema);
			LegacySchemaAdoption.migrate(flyway, false);
			assertEquals(3, count(connection, "SELECT count(*) FROM flyway_schema_history"));
		});
	}

	@Test
	void studentIdMigrationStandardisesExistingIdsAndEnforcesTheFormat() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			migrateTo(schema, "2");
			insertUser(connection, " Z1234567\t");
			insertUser(connection, "z7654321");
			insertUser(connection, null);
			flyway(schema).migrate();

			assertEquals(1, count(connection, "SELECT count(*) FROM users WHERE student_id = 'z1234567'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM users WHERE student_id = 'z7654321'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM users WHERE student_id IS NULL"));
			assertEquals(8, count(connection, "SELECT character_maximum_length FROM information_schema.columns "
					+ "WHERE table_schema = '" + schema + "' AND table_name = 'users' AND column_name = 'student_id'"));
			for (String bad : new String[] {"Z1234567", " z1234567", "z123456", "z12345678", "z123456a", "", "abc"}) {
				SQLException refused = assertThrows(SQLException.class, () -> insertUser(connection, bad), bad);
				// 23514 is the check constraint; 22001 is the shorter column. Either way nothing is stored.
				assertTrue(refused.getSQLState().equals("23514") || refused.getSQLState().equals("22001"), bad);
			}
			validateWithHibernate(schema);
		});
	}

	@Test
	void studentIdMigrationTrimsExactlyTheWhitespaceTheRuntimeParserTrims() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			migrateTo(schema, "2");
			List<Character> whitespace = new ArrayList<>();
			for (char c = 0; c < Character.MAX_VALUE; c++) {
				if (Character.isWhitespace(c)) {
					whitespace.add(c);
				}
			}
			assertTrue(whitespace.contains('\u2003'), "EM SPACE is part of the supported padding");
			// One row per whitespace character, each with a different ID, padded on both sides.
			for (int i = 0; i < whitespace.size(); i++) {
				char pad = whitespace.get(i);
				insertUser(connection, pad + "Z" + String.format("%07d", i) + pad);
			}

			flyway(schema).migrate();

			for (int i = 0; i < whitespace.size(); i++) {
				String expected = StudentId.parse(whitespace.get(i) + "Z" + String.format("%07d", i) + whitespace.get(i));
				assertEquals(1, count(connection, "SELECT count(*) FROM users WHERE student_id = '" + expected + "'"),
						"U+" + Integer.toHexString(whitespace.get(i)));
			}
		});
	}

	@Test
	void studentIdMigrationRefusesPaddingTheRuntimeParserDoesNotTrim() throws Exception {
		// Non-breaking and zero-width characters are not whitespace to Java's strip(), so sign-in refuses them.
		for (char notWhitespace : new char[] {'\u00a0', '\u2007', '\u202f', '\u0085', '\u200b', '\ufeff'}) {
			assertThrows(StudentId.InvalidException.class, () -> StudentId.parse(notWhitespace + "z1234567"));
			withIsolatedSchema((schema, connection) -> {
				migrateTo(schema, "2");
				insertUser(connection, notWhitespace + "z1234567");

				assertThrows(FlywayException.class, () -> flyway(schema).migrate());

				assertEquals(1, count(connection, "SELECT count(*) FROM users WHERE student_id IS NOT NULL"));
				assertEquals(0, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE version = '3' AND success"));
			});
		}
	}

	@Test
	void studentIdMigrationFindsCollisionsBetweenDifferentlyPaddedSpellings() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			migrateTo(schema, "2");
			insertUser(connection, "\u2003z1234567");
			insertUser(connection, "Z1234567\u3000");

			FlywayException refused = assertThrows(FlywayException.class, () -> flyway(schema).migrate());

			assertFalse(String.valueOf(refused.getMessage()).contains("1234567"), "the error text must not carry an ID");
			assertEquals(2, count(connection, "SELECT count(*) FROM users"));
		});
	}

	@Test
	void studentIdMigrationRefusesRowsItCouldNotStandardiseAndChangesNothing() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			migrateTo(schema, "2");
			insertUser(connection, "Z1234567");
			insertUser(connection, "not-a-zid");

			assertThrows(FlywayException.class, () -> flyway(schema).migrate());

			assertEquals(1, count(connection, "SELECT count(*) FROM users WHERE student_id = 'Z1234567'"));
			assertEquals(1, count(connection, "SELECT count(*) FROM users WHERE student_id = 'not-a-zid'"));
			assertEquals(0, count(connection, "SELECT count(*) FROM flyway_schema_history WHERE version = '3' AND success"));
		});
	}

	@Test
	void studentIdMigrationRefusesIdsThatOnlyDifferInCaseOrWhitespace() throws Exception {
		withIsolatedSchema((schema, connection) -> {
			migrateTo(schema, "2");
			insertUser(connection, "z1234567");
			insertUser(connection, " Z1234567");

			assertThrows(FlywayException.class, () -> flyway(schema).migrate());

			assertEquals(2, count(connection, "SELECT count(*) FROM users"));
			assertEquals(1, count(connection, "SELECT count(*) FROM users WHERE student_id = ' Z1234567'"));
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

	private void migrateTo(String schema, String version) {
		Flyway.configure().configuration(flyway(schema).getConfiguration()).target(version).load().migrate();
	}

	private static void insertUser(Connection connection, String studentId) throws SQLException {
		try (PreparedStatement insert = connection.prepareStatement("INSERT INTO users(id,display_name,email,student_id,"
				+ "status,created_at,updated_at) VALUES (?,?,?,?,'ACTIVE',now(),now())")) {
			UUID id = UUID.randomUUID();
			insert.setObject(1, id);
			insert.setString(2, "Student");
			insert.setString(3, id + "@unsw.invalid");
			insert.setString(4, studentId);
			insert.executeUpdate();
		}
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
