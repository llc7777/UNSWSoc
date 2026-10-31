package com.unswsoc.backend.vc;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The one definition of a student ID (UNSW zID): a lowercase "z" and seven digits. Whatever a wallet
 * discloses is parsed here before any account lookup, so "Z1234567" and " z1234567 " are the same
 * student and nothing malformed reaches the users table. The accepted shape is also enforced by the
 * check constraint ck_users_student_id_format (migration V3), which must be changed together with this.
 */
public final class StudentId {

	public static final int LENGTH = 8;
	public static final String PATTERN = "z[0-9]{7}";
	/** The reason code for a result that carries no student ID, from the VC adapter and from parse alike. */
	public static final String MISSING_CODE = "STUDENT_ID_" + Problem.MISSING;

	private static final Pattern CANONICAL = Pattern.compile(PATTERN);

	/** Why a disclosed value was rejected. */
	public enum Problem { MISSING, TOO_LONG, INVALID_FORMAT }

	/** Never carries the offending value: it may be a real student's ID in the wrong shape. */
	public static class InvalidException extends IllegalArgumentException {

		private final Problem problem;

		InvalidException(Problem problem) {
			super("Invalid student ID: " + problem);
			this.problem = problem;
		}

		public Problem problem() {
			return problem;
		}
	}

	private StudentId() {}

	/**
	 * Trims surrounding whitespace and lowercases, then checks the format.
	 *
	 * @throws InvalidException if the value is missing, longer than a zID or not shaped like one
	 */
	public static String parse(String raw) {
		if (raw == null) {
			throw new InvalidException(Problem.MISSING);
		}
		String id = raw.strip().toLowerCase(Locale.ROOT);
		if (id.isEmpty()) {
			throw new InvalidException(Problem.MISSING);
		}
		if (id.length() > LENGTH) {
			throw new InvalidException(Problem.TOO_LONG);
		}
		if (!CANONICAL.matcher(id).matches()) {
			throw new InvalidException(Problem.INVALID_FORMAT);
		}
		return id;
	}
}
