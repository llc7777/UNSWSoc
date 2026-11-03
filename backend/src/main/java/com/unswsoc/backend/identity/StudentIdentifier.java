package com.unswsoc.backend.identity;

/** Exact opaque identifier from the single pinned Education issuer. Never normalize it. */
public final class StudentIdentifier {

	public static final int MAX_LENGTH = 128;

	private StudentIdentifier() {}

	/** Matches the runtime's UTF-16 length and JavaScript trim boundary, with valid Unicode for storage. */
	public static boolean isValid(String value) {
		if (value == null || value.isEmpty() || value.length() > MAX_LENGTH
				|| edgeWhitespace(value.charAt(0)) || edgeWhitespace(value.charAt(value.length() - 1))) {
			return false;
		}
		for (int i = 0; i < value.length(); i++) {
			char current = value.charAt(i);
			if (current <= 0x1f || current == 0x7f) {
				return false;
			}
			if (Character.isHighSurrogate(current)) {
				if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(++i))) {
					return false;
				}
			} else if (Character.isLowSurrogate(current)) {
				return false;
			}
		}
		return true;
	}

	public static void requireValid(String value) {
		if (!isValid(value)) {
			throw new IllegalArgumentException("Invalid student identifier");
		}
	}

	private static boolean edgeWhitespace(char value) {
		return Character.isWhitespace(value) || Character.isSpaceChar(value) || value == '\ufeff';
	}
}
