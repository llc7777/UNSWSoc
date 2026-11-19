package com.unswsoc.backend.entity;

import com.unswsoc.backend.identity.StudentIdentifier;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "users", uniqueConstraints = @UniqueConstraint(name = "uk_user_email", columnNames = "email"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

	/** Given to accounts created at sign-in until the student chooses a name (H18CBANANA-53). */
	public static final String PLACEHOLDER_DISPLAY_NAME = "UNSW student";

	/** Domain of the undeliverable email given to accounts created at sign-in. */
	private static final String PLACEHOLDER_EMAIL_DOMAIN = "@unsw.invalid";

	// Starts with a visible letter (any language), then letters, combining marks, spaces, hyphens, apostrophes or
	// full stops. No digits, so a zID can't be used.
	private static final Pattern DISPLAY_NAME = Pattern.compile("\\p{L}[\\p{L}\\p{M} .'\\-]*");
	// Hangul fillers are Unicode letters but render as nothing, so a name of them looks blank to executives
	private static final Pattern INVISIBLE_LETTERS = Pattern.compile("[\\u115F\\u1160\\u3164\\uFFA0]");
	private static final int DISPLAY_NAME_MIN = 2;
	private static final int DISPLAY_NAME_MAX = 50;

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "display_name", nullable = false, length = 100)
	private String displayName;

	@Column(nullable = false, length = 254)
	private String email;

	/** The exact student identifier disclosed by EDU_VC at sign-in. Null for users who have not signed in that way. */
	@Column(name = "student_id", unique = true, length = StudentIdentifier.MAX_LENGTH)
	private String studentId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private UserStatus status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public User(String displayName, String email, UserStatus status) {
		this.displayName = Objects.requireNonNull(displayName, "displayName is required");
		this.email = Objects.requireNonNull(email, "email is required");
		this.status = Objects.requireNonNull(status, "status is required");
		if (displayName.isBlank() || email.isBlank()) {
			throw new IllegalArgumentException("displayName and email must not be blank");
		}
	}

	/**
	 * Account created on first sign-in. The sign-in profile discloses only the student ID, which is
	 * private, so neither the display name nor the email may be derived from it: any screen that lists
	 * names would otherwise expose student identifiers. Both columns are NOT NULL (and ddl-auto=update cannot relax
	 * that), so they hold non-identifying placeholders until the user sets real values. The email is
	 * unique per user, and ".invalid" can never be delivered to.
	 */
	public static User forStudentId(String studentId) {
		StudentIdentifier.requireValid(studentId);
		User user = new User(PLACEHOLDER_DISPLAY_NAME, UUID.randomUUID() + PLACEHOLDER_EMAIL_DOMAIN, UserStatus.ACTIVE);
		user.studentId = studentId;
		return user;
	}

	/** Links an account created another way (the demo seed data) to its exact student identifier. */
	public void linkStudentId(String studentId) {
		StudentIdentifier.requireValid(studentId);
		if (this.studentId != null) {
			throw new IllegalStateException("This account already has a student ID");
		}
		this.studentId = studentId;
	}

	public void setStatus(UserStatus status) {
		this.status = Objects.requireNonNull(status, "status is required");
	}

	/** Whether the email is the sign-in placeholder rather than a real address. */
	public boolean hasPlaceholderEmail() {
		return email.endsWith(PLACEHOLDER_EMAIL_DOMAIN);
	}

	/** Whether the student still has the sign-in placeholder and should choose a name. */
	public boolean needsDisplayName() {
		return PLACEHOLDER_DISPLAY_NAME.equals(displayName);
	}

	/** The name executives see instead of the student number. Spaces are trimmed and collapsed. */
	public void changeDisplayName(String name) {
		String cleaned = name == null ? "" : name.strip().replaceAll("\\s+", " ");
		if (cleaned.length() < DISPLAY_NAME_MIN || cleaned.length() > DISPLAY_NAME_MAX) {
			throw new IllegalArgumentException(
					"Display name must be " + DISPLAY_NAME_MIN + " to " + DISPLAY_NAME_MAX + " characters");
		}
		if (!DISPLAY_NAME.matcher(cleaned).matches() || INVISIBLE_LETTERS.matcher(cleaned).find()) {
			throw new IllegalArgumentException(
					"Display name can only use letters, spaces, hyphens, apostrophes and full stops");
		}
		if (cleaned.equalsIgnoreCase(PLACEHOLDER_DISPLAY_NAME)) {
			throw new IllegalArgumentException("Choose a name other than " + PLACEHOLDER_DISPLAY_NAME);
		}
		this.displayName = cleaned;
	}

	@PrePersist
	private void onCreate() {
		// Persistence metadata uses wall time; business rules use the shared service Clock.
		Instant now = Instant.now();
		createdAt = now;
		updatedAt = now;
	}

	@PreUpdate
	private void onUpdate() {
		updatedAt = Instant.now();
	}
}
