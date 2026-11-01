package com.unswsoc.backend.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.flywaydb.core.Flyway;

/** Adopts only the known Hibernate schema, with explicit operator consent and no data deletion. */
public final class LegacySchemaAdoption {

	private static final Map<String, Map<String, Column>> TABLES = knownTables();
	private static final List<ForeignKey> FOREIGN_KEYS = foreignKeys();
	private static final Map<String, List<Check>> CHECKS = knownChecks();

	private LegacySchemaAdoption() {
	}

	public static void migrate(Flyway flyway, boolean allowAdoption) {
		try (Connection connection = flyway.getConfiguration().getDataSource().getConnection()) {
			String schema = flyway.getConfiguration().getDefaultSchema();
			if (schema == null) {
				schema = connection.getSchema();
			}
			// Serialize adoption as well as Flyway initialization across backend instances.
			try (PreparedStatement lock = connection.prepareStatement("SELECT pg_advisory_lock(hashtext(?))")) {
				lock.setString(1, "unswsoc:flyway:" + schema);
				lock.execute();
			}
			try {
				Set<String> actualTables = tableNames(connection, schema);
				String history = flyway.getConfiguration().getTable();
				if (!actualTables.isEmpty() && !actualTables.contains(history)) {
					if (!allowAdoption) {
						throw unsupported("Existing tables have no Flyway history. Back up the database, then explicitly "
								+ "enable APP_DB_ADOPT_LEGACY=true for the verified Hibernate schema");
					}
					verifyKnownSchema(connection, schema, actualTables);
					Flyway.configure().configuration(flyway.getConfiguration()).baselineVersion("1")
							.baselineDescription("Verified pre-Flyway Hibernate schema").load().baseline();
				}
				flyway.migrate();
			} finally {
				try (PreparedStatement unlock = connection.prepareStatement("SELECT pg_advisory_unlock(hashtext(?))")) {
					unlock.setString(1, "unswsoc:flyway:" + schema);
					unlock.execute();
				}
			}
		} catch (SQLException exception) {
			throw new IllegalStateException("Unable to inspect the database migration state", exception);
		}
	}

	private static void verifyKnownSchema(Connection connection, String schema, Set<String> actualTables)
			throws SQLException {
		Set<String> required = new TreeSet<>(TABLES.keySet());
		required.remove("membership_issuance_jobs");
		if (!actualTables.containsAll(required) || !TABLES.keySet().containsAll(actualTables)) {
			throw unsupported("Expected the 13 known application tables and optional membership_issuance_jobs; found "
					+ new TreeSet<>(actualTables));
		}
		for (String table : actualTables) {
			Map<String, Column> expected = TABLES.get(table);
			Map<String, Column> actual = columns(connection, schema, table);
			if (!expected.keySet().containsAll(actual.keySet())) {
				throw unsupported("Unknown columns in " + table);
			}
			for (Map.Entry<String, Column> entry : expected.entrySet()) {
				Column found = actual.get(entry.getKey());
				Column wanted = entry.getValue();
				if ((found == null && !wanted.optional()) || (found != null && !wanted.matches(found))) {
					throw unsupported("Unsupported column " + table + "." + entry.getKey());
				}
			}
			verifyPrimaryKey(connection, schema, table);
			verifyChecks(connection, schema, table, actual.keySet());
		}
		for (ForeignKey key : FOREIGN_KEYS) {
			if (actualTables.contains(key.table()) && columns(connection, schema, key.table()).containsKey(key.column())) {
				verifyForeignKey(connection, schema, key);
			}
		}
		verifyUnique(connection, schema, "users", Set.of("email"));
		verifyStudentIdIndex(connection, schema);
		verifyUnique(connection, schema, "societies", Set.of("slug"));
		verifyUnique(connection, schema, "memberships", Set.of("user_id", "society_id"));
		verifyUnique(connection, schema, "events", Set.of("slug"));
		verifyUnique(connection, schema, "votes", Set.of("slug"));
		verifyUnique(connection, schema, "event_registrations", Set.of("event_id", "user_id"));
		verifyUnique(connection, schema, "attendance_records", Set.of("event_id", "user_id"));
		verifyUnique(connection, schema, "vote_options", Set.of("vote_id", "position"));
		verifyUnique(connection, schema, "vote_options", Set.of("id", "vote_id"));
		verifyUnique(connection, schema, "vote_ballots", Set.of("vote_id", "user_id"));
		if (actualTables.contains("membership_issuance_jobs")) {
			verifyUnique(connection, schema, "membership_issuance_jobs", Set.of("application_id"));
		}
		verifyScopedRoleIndex(connection, schema);
		verifyBallotCompositeKey(connection, schema);
	}

	private static void verifyChecks(Connection connection, String schema, String table, Set<String> columns)
			throws SQLException {
		Set<String> actual = new HashSet<>();
		try (PreparedStatement statement = connection.prepareStatement("""
				SELECT pg_get_expr(c.conbin, c.conrelid), c.convalidated FROM pg_constraint c
				JOIN pg_class t ON t.oid = c.conrelid JOIN pg_namespace n ON n.oid = t.relnamespace
				WHERE n.nspname = ? AND t.relname = ? AND c.contype = 'c'
				""")) {
			statement.setString(1, schema);
			statement.setString(2, table);
			try (ResultSet result = statement.executeQuery()) {
				while (result.next()) {
					if (!result.getBoolean(2)) {
						throw unsupported("Unvalidated CHECK on " + table);
					}
					actual.add(normalizeCheck(result.getString(1)));
				}
			}
		}
		// Let PostgreSQL parse the expected expressions with the same column types. Keeping its
		// deparsed parentheses distinguishes different Boolean grouping without a custom SQL parser.
		String temporaryTable = "unswsoc_checks_" + UUID.randomUUID().toString().replace("-", "");
		try (java.sql.Statement statement = connection.createStatement()) {
			statement.execute("CREATE TEMP TABLE " + quote(temporaryTable) + " (LIKE " + quote(schema) + "." + quote(table) + ")");
		}
		try {
			Set<String> permitted = new HashSet<>();
			int sequence = 0;
			for (Check check : CHECKS.getOrDefault(table, List.of())) {
				if (columns.containsAll(check.columns())) {
					Set<String> variants = new HashSet<>();
					for (String definition : check.definitions()) {
						variants.add(deparseExpectedCheck(connection, temporaryTable, "expected_" + sequence++, definition));
					}
					permitted.addAll(variants);
					if (variants.stream().noneMatch(actual::contains)) {
						throw unsupported("Missing or changed CHECK on " + table + " " + check.columns());
					}
				}
			}
			if (!permitted.containsAll(actual)) {
				throw unsupported("Unknown CHECK constraint on " + table);
			}
		} finally {
			try (java.sql.Statement statement = connection.createStatement()) {
				statement.execute("DROP TABLE pg_temp." + quote(temporaryTable));
			}
		}
	}

	private static String deparseExpectedCheck(Connection connection, String table, String name, String definition)
			throws SQLException {
		try (java.sql.Statement statement = connection.createStatement()) {
			statement.execute("ALTER TABLE pg_temp." + quote(table) + " ADD CONSTRAINT " + quote(name)
					+ " CHECK (" + definition + ")");
		}
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT pg_get_expr(conbin, conrelid) FROM pg_constraint WHERE conrelid = ?::regclass AND conname = ?")) {
			statement.setString(1, "pg_temp." + quote(table));
			statement.setString(2, name);
			try (ResultSet result = statement.executeQuery()) {
				if (!result.next()) {
					throw new IllegalStateException("Unable to deparse expected schema constraint");
				}
				return normalizeCheck(result.getString(1));
			}
		}
	}

	private static String quote(String identifier) {
		return "\"" + identifier.replace("\"", "\"\"") + "\"";
	}

	private static String normalizeCheck(String sql) {
		StringBuilder normalized = new StringBuilder();
		int syntaxStart = 0;
		int position = 0;
		while (position < sql.length()) {
			if (sql.charAt(position) != '\'') {
				position++;
				continue;
			}
			normalized.append(normalizeSyntax(sql.substring(syntaxStart, position)));
			int end = quotedLiteralEnd(sql, position);
			// Literal case, whitespace, casts and escaped quotes are data, not SQL formatting.
			normalized.append(sql, position, end);
			position = end;
			syntaxStart = end;
		}
		normalized.append(normalizeSyntax(sql.substring(syntaxStart)));
		return sortEnumArrays(normalized.toString());
	}

	private static String normalizeSyntax(String syntax) {
		return syntax.toUpperCase(java.util.Locale.ROOT).replaceAll("\\s+", "")
				.replace("::CHARACTERVARYING", "").replace("::TEXT[]", "").replace("::TEXT", "")
				.replace("\"", "");
	}

	private static int quotedLiteralEnd(String sql, int start) {
		boolean escaped = start > 0 && (sql.charAt(start - 1) == 'E' || sql.charAt(start - 1) == 'e')
				&& (start < 2 || !Character.isJavaIdentifierPart(sql.charAt(start - 2)));
		int position = start + 1;
		while (position < sql.length()) {
			char current = sql.charAt(position++);
			if (escaped && current == '\\') {
				position++;
			} else if (current == '\'') {
				if (position < sql.length() && sql.charAt(position) == '\'') {
					position++;
				} else {
					return position;
				}
			}
		}
		throw unsupported("Unterminated CHECK string literal");
	}

	private static String sortEnumArrays(String sql) {
		StringBuilder result = new StringBuilder();
		int position = 0;
		while (position < sql.length()) {
			if (sql.charAt(position) == '\'') {
				int end = quotedLiteralEnd(sql, position);
				result.append(sql, position, end);
				position = end;
				continue;
			}
			// PostgreSQL renders IN as ANY(ARRAY[...]); only whole enum values may be reordered.
			if (sql.startsWith("ARRAY[", position)) {
				List<String> values = new ArrayList<>();
				int cursor = position + "ARRAY[".length();
				while (cursor < sql.length() && sql.charAt(cursor) == '\'') {
					int end = quotedLiteralEnd(sql, cursor);
					values.add(sql.substring(cursor, end));
					cursor = end;
					if (cursor < sql.length() && sql.charAt(cursor) == ',') {
						cursor++;
					} else {
						break;
					}
				}
				if (values.size() > 1 && cursor < sql.length() && sql.charAt(cursor) == ']') {
					values.sort(String::compareTo);
					result.append("ARRAY[").append(String.join(",", values)).append(']');
					position = cursor + 1;
					continue;
				}
			}
			result.append(sql.charAt(position++));
		}
		return result.toString();
	}

	private static void verifyBallotCompositeKey(Connection connection, String schema) throws SQLException {
		Map<String, Map<String, String>> constraints = new HashMap<>();
		try (ResultSet result = connection.getMetaData().getImportedKeys(null, schema, "vote_ballots")) {
			while (result.next()) {
				if (schema.equals(result.getString("PKTABLE_SCHEM")) && "vote_options".equals(result.getString("PKTABLE_NAME"))) {
					constraints.computeIfAbsent(result.getString("FK_NAME"), ignored -> new HashMap<>())
							.put(result.getString("FKCOLUMN_NAME"), result.getString("PKCOLUMN_NAME"));
				}
			}
		}
		if (!constraints.containsValue(Map.of("option_id", "id", "vote_id", "vote_id"))) {
			throw unsupported("Missing composite ballot-option foreign key");
		}
	}

	private static Set<String> tableNames(Connection connection, String schema) throws SQLException {
		Set<String> tables = new HashSet<>();
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT table_name FROM information_schema.tables WHERE table_schema = ? AND table_type = 'BASE TABLE'")) {
			statement.setString(1, schema);
			try (ResultSet result = statement.executeQuery()) {
				while (result.next()) {
					tables.add(result.getString(1));
				}
			}
		}
		return tables;
	}

	private static Map<String, Column> columns(Connection connection, String schema, String table) throws SQLException {
		Map<String, Column> result = new HashMap<>();
		try (PreparedStatement statement = connection.prepareStatement("""
				SELECT column_name, udt_name, character_maximum_length, is_nullable
				FROM information_schema.columns WHERE table_schema = ? AND table_name = ?
				""")) {
			statement.setString(1, schema);
			statement.setString(2, table);
			try (ResultSet rows = statement.executeQuery()) {
				while (rows.next()) {
					result.put(rows.getString(1), new Column(rows.getString(2), rows.getInt(3),
							"YES".equals(rows.getString(4)), false));
				}
			}
		}
		return result;
	}

	private static void verifyPrimaryKey(Connection connection, String schema, String table) throws SQLException {
		Set<String> columns = new HashSet<>();
		try (ResultSet result = connection.getMetaData().getPrimaryKeys(null, schema, table)) {
			while (result.next()) {
				columns.add(result.getString("COLUMN_NAME"));
			}
		}
		if (!columns.equals(Set.of("roles".equals(table) ? "name" : "id"))) {
			throw unsupported("Unsupported primary key on " + table);
		}
	}

	private static void verifyForeignKey(Connection connection, String schema, ForeignKey key) throws SQLException {
		try (ResultSet result = connection.getMetaData().getImportedKeys(null, schema, key.table())) {
			while (result.next()) {
				if (key.column().equals(result.getString("FKCOLUMN_NAME"))
						&& schema.equals(result.getString("PKTABLE_SCHEM"))
						&& key.target().equals(result.getString("PKTABLE_NAME"))
						&& key.targetColumn().equals(result.getString("PKCOLUMN_NAME"))) {
					return;
				}
			}
		}
		throw unsupported("Missing foreign key for " + key.table() + "." + key.column());
	}

	private static void verifyUnique(Connection connection, String schema, String table, Set<String> wanted)
			throws SQLException {
		Map<String, Set<String>> indexes = new HashMap<>();
		try (ResultSet result = connection.getMetaData().getIndexInfo(null, schema, table, true, false)) {
			while (result.next()) {
				String name = result.getString("INDEX_NAME");
				String column = result.getString("COLUMN_NAME");
				if (name != null && column != null && result.getString("FILTER_CONDITION") == null) {
					indexes.computeIfAbsent(name, ignored -> new HashSet<>()).add(column);
				}
			}
		}
		if (!indexes.containsValue(wanted)) {
			throw unsupported("Missing unique key on " + table + " " + wanted);
		}
	}

	private static void verifyStudentIdIndex(Connection connection, String schema) throws SQLException {
		// V2's IF NOT EXISTS checks the name only, so an incompatible relation must fail before baseline.
		try (PreparedStatement statement = connection.prepareStatement("""
				SELECT i.indisunique AND i.indisvalid AND i.indisready AND i.indislive AND i.indimmediate
				  AND NOT i.indnullsnotdistinct AND i.indpred IS NULL AND i.indexprs IS NULL
				  AND i.indnkeyatts = 1 AND i.indnatts = 1 AND i.indkey[0] = a.attnum
				  AND t.relname = 'users' AND t.relnamespace = n.oid AS compatible
				FROM pg_class named JOIN pg_namespace n ON n.oid = named.relnamespace
				LEFT JOIN pg_index i ON i.indexrelid = named.oid
				LEFT JOIN pg_class t ON t.oid = i.indrelid
				LEFT JOIN pg_attribute a ON a.attrelid = t.oid AND a.attname = 'student_id' AND NOT a.attisdropped
				WHERE n.nspname = ? AND named.relname = 'uk_user_student_id'
				""")) {
			statement.setString(1, schema);
			try (ResultSet result = statement.executeQuery()) {
				if (result.next() && !result.getBoolean("compatible")) {
					throw unsupported("Incompatible uk_user_student_id; expected a valid unique index on users.student_id");
				}
			}
		}
		if (columns(connection, schema, "users").containsKey("student_id")) {
			try (java.sql.Statement statement = connection.createStatement();
					ResultSet result = statement.executeQuery("SELECT 1 FROM " + quote(schema) + ".users "
							+ "WHERE student_id IS NOT NULL GROUP BY student_id HAVING count(*) > 1 LIMIT 1")) {
				if (result.next()) {
					throw unsupported("Duplicate users.student_id values prevent the required unique index");
				}
			}
		}
	}

	private static void verifyScopedRoleIndex(Connection connection, String schema) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement("""
				SELECT ARRAY(SELECT a.attname FROM unnest(i.indkey::smallint[]) WITH ORDINALITY AS k(attnum, position)
				  JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = k.attnum ORDER BY k.position)
				FROM pg_index i JOIN pg_class t ON t.oid = i.indrelid
				JOIN pg_namespace n ON n.oid = t.relnamespace
				WHERE n.nspname = ? AND t.relname = 'role_assignments'
				  AND i.indisunique AND i.indnullsnotdistinct AND i.indisvalid AND i.indisready
				  AND i.indpred IS NULL AND i.indexprs IS NULL AND i.indnkeyatts = 3 AND i.indnatts = 3
				""")) {
			statement.setString(1, schema);
			try (ResultSet result = statement.executeQuery()) {
				while (result.next()) {
					String[] keys = (String[]) result.getArray(1).getArray();
					if (Arrays.equals(keys, new String[] {"user_id", "role_name", "society_id"})) {
						return;
					}
				}
			}
		}
		throw unsupported("Missing NULLS NOT DISTINCT role scope uniqueness");
	}

	private static IllegalStateException unsupported(String reason) {
		return new IllegalStateException("Legacy schema adoption refused: " + reason
				+ ". No automatic baseline is permitted for unknown schemas; review a backup before writing a migration.");
	}

	private static Map<String, Map<String, Column>> knownTables() {
		Map<String, Map<String, Column>> tables = new LinkedHashMap<>();
		tables.put("users", table("id:u display_name:v100 email:v254 student_id:v20?* status:v20 created_at:t updated_at:t"));
		tables.put("societies", table("id:u slug:v100 name:v150 description:v2000 category:v20?* status:v20 "
				+ "requested_by_id:u?* reviewed_by_id:u?* rejection_reason:v500?* created_at:t updated_at:t"));
		tables.put("roles", table("name:v20"));
		tables.put("role_assignments", table("id:u user_id:u role_name:v20 society_id:u? title:v50?*"));
		tables.put("memberships", table("id:u user_id:u society_id:u status:v20 joined_at:t expires_at:t?"));
		tables.put("membership_applications", table("id:u applicant_id:u society_id:u status:v20 applied_at:t "
				+ "reviewed_at:t? reviewed_by_id:u?"));
		tables.put("credential_verification_results", table("id:u user_id:u application_id:u? "
				+ "verification_purpose:v30 verification_status:v20 verified_at:t"));
		tables.put("events", table("id:u slug:v100 society_id:u title:v150 description:v2000 location:v200 "
				+ "starts_at:t ends_at:t status:v20"));
		tables.put("event_registrations", table("id:u user_id:u event_id:u status:v20 registered_at:t"));
		tables.put("attendance_records", table("id:u event_id:u user_id:u verification_result_id:u? checked_in_at:t"));
		tables.put("votes", table("id:u slug:v100 society_id:u title:v150 description:v2000 opens_at:t closes_at:t status:v20"));
		tables.put("vote_options", table("id:u vote_id:u label:v150 position:i"));
		tables.put("vote_ballots", table("id:u vote_id:u option_id:u user_id:u verification_result_id:u? cast_at:t"));
		tables.put("membership_issuance_jobs", table("id:u application_id:u membership_id:u status:v32 queued_at:t "
				+ "valid_from:t valid_until:t"));
		return Map.copyOf(tables);
	}

	private static Map<String, List<Check>> knownChecks() {
		Map<String, List<Check>> checks = new HashMap<>();
		checks.put("users", List.of(check("status", "status IN ('ACTIVE','SUSPENDED')")));
		checks.put("societies", List.of(
				check("status", "status IN ('PENDING','APPROVED','REJECTED','SUSPENDED')",
						"status IN ('PENDING','APPROVED','SUSPENDED')"),
				check("category", "category IN ('FACULTY','CULTURAL','FAITH','SPECIAL_INTEREST','SOCIAL_JUSTICE','SPORT')")));
		checks.put("roles", List.of(check("name", "name IN ('STUDENT','EXECUTIVE','ADMIN')")));
		checks.put("role_assignments", List.of(check("role_name society_id",
				"(role_name = 'EXECUTIVE' AND society_id IS NOT NULL) OR (role_name IN ('STUDENT','ADMIN') AND society_id IS NULL)")));
		checks.put("memberships", List.of(check("status", "status IN ('ACTIVE','EXPIRED','REVOKED')"),
				check("expires_at joined_at", "expires_at IS NULL OR expires_at > joined_at")));
		checks.put("membership_applications", List.of(check("status", "status IN ('PENDING','APPROVED','REJECTED')"),
				check("status reviewed_at reviewed_by_id applied_at", "(status = 'PENDING' AND reviewed_at IS NULL AND reviewed_by_id IS NULL) "
						+ "OR (status IN ('APPROVED','REJECTED') AND reviewed_at IS NOT NULL AND reviewed_by_id IS NOT NULL AND reviewed_at >= applied_at)")));
		checks.put("credential_verification_results", List.of(
				check("verification_purpose", "verification_purpose IN ('STUDENT_ELIGIBILITY','MEMBERSHIP_ELIGIBILITY','EVENT_CHECK_IN','VOTING_ELIGIBILITY')"),
				check("verification_status", "verification_status IN ('VALID','INVALID','EXPIRED','REVOKED','ERROR')")));
		checks.put("events", List.of(check("status", "status IN ('DRAFT','PUBLISHED','COMPLETED','CANCELLED')"),
				check("ends_at starts_at", "ends_at > starts_at")));
		checks.put("event_registrations", List.of(check("status", "status IN ('REGISTERED','CANCELLED')")));
		checks.put("votes", List.of(check("status", "status IN ('DRAFT','OPEN','CLOSED','CANCELLED')"),
				check("closes_at opens_at", "closes_at > opens_at")));
		checks.put("vote_options", List.of(check("position", "position >= 1")));
		checks.put("membership_issuance_jobs", List.of(check("status", "status IN ('WAITING_FOR_HOLDER')"),
				check("valid_until valid_from queued_at", "valid_until > valid_from AND queued_at >= valid_from AND queued_at < valid_until")));
		return Map.copyOf(checks);
	}

	private static Check check(String columns, String... definitions) {
		return new Check(Set.of(columns.split(" ")), List.of(definitions));
	}

	private static Map<String, Column> table(String description) {
		Map<String, Column> columns = new HashMap<>();
		for (String field : description.split(" ")) {
			String[] parts = field.split(":");
			String spec = parts[1];
			String type = switch (spec.charAt(0)) {
				case 'u' -> "uuid";
				case 'v' -> "varchar";
				case 't' -> "timestamptz";
				case 'i' -> "int4";
				default -> throw new IllegalArgumentException("Unknown column specification");
			};
			int length = "varchar".equals(type) ? Integer.parseInt(spec.substring(1).replace("?", "").replace("*", "")) : 0;
			columns.put(parts[0], new Column(type, length, spec.contains("?"), spec.contains("*")));
		}
		return Map.copyOf(columns);
	}

	private static List<ForeignKey> foreignKeys() {
		List<ForeignKey> keys = new ArrayList<>();
		for (String table : Arrays.asList("role_assignments", "memberships", "credential_verification_results",
				"event_registrations", "attendance_records", "vote_ballots")) {
			keys.add(new ForeignKey(table, "user_id", "users", "id"));
		}
		for (String table : Arrays.asList("role_assignments", "memberships", "membership_applications", "events", "votes")) {
			keys.add(new ForeignKey(table, "society_id", "societies", "id"));
		}
		for (String column : Arrays.asList("requested_by_id", "reviewed_by_id")) {
			keys.add(new ForeignKey("societies", column, "users", "id"));
		}
		keys.add(new ForeignKey("role_assignments", "role_name", "roles", "name"));
		keys.add(new ForeignKey("membership_applications", "applicant_id", "users", "id"));
		keys.add(new ForeignKey("membership_applications", "reviewed_by_id", "users", "id"));
		keys.add(new ForeignKey("credential_verification_results", "application_id", "membership_applications", "id"));
		keys.add(new ForeignKey("event_registrations", "event_id", "events", "id"));
		keys.add(new ForeignKey("attendance_records", "event_id", "events", "id"));
		keys.add(new ForeignKey("attendance_records", "verification_result_id", "credential_verification_results", "id"));
		keys.add(new ForeignKey("vote_options", "vote_id", "votes", "id"));
		keys.add(new ForeignKey("vote_ballots", "vote_id", "votes", "id"));
		keys.add(new ForeignKey("vote_ballots", "option_id", "vote_options", "id"));
		keys.add(new ForeignKey("vote_ballots", "verification_result_id", "credential_verification_results", "id"));
		keys.add(new ForeignKey("membership_issuance_jobs", "application_id", "membership_applications", "id"));
		keys.add(new ForeignKey("membership_issuance_jobs", "membership_id", "memberships", "id"));
		return List.copyOf(keys);
	}

	private record ForeignKey(String table, String column, String target, String targetColumn) {
	}

	private record Check(Set<String> columns, List<String> definitions) {
	}

	private record Column(String type, int length, boolean nullable, boolean optional) {
		boolean matches(Column other) {
			return type.equals(other.type) && length == other.length && nullable == other.nullable;
		}
	}
}
