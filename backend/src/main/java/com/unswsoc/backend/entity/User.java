package com.unswsoc.backend.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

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

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "display_name", nullable = false, length = 100)
	private String displayName;

	@Column(nullable = false, length = 254)
	private String email;

	/** The zID disclosed by EDU_VC at sign-in. Null for users who have not signed in that way. */
	@Column(name = "student_id", unique = true, length = 20)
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
	 * names would otherwise expose zIDs. Both columns are NOT NULL (and ddl-auto=update cannot relax
	 * that), so they hold non-identifying placeholders until the user sets real values. The email is
	 * unique per user, and ".invalid" can never be delivered to.
	 */
	public static User forStudentId(String studentId) {
		if (studentId == null || studentId.isBlank()) {
			throw new IllegalArgumentException("studentId must not be blank");
		}
		User user = new User("UNSW student", UUID.randomUUID() + "@unsw.invalid", UserStatus.ACTIVE);
		user.studentId = studentId;
		return user;
	}

	/** Links an account that was created another way (the demo seed data) to the zID it signs in with. */
	public void linkStudentId(String studentId) {
		if (studentId == null || studentId.isBlank()) {
			throw new IllegalArgumentException("studentId must not be blank");
		}
		if (this.studentId != null) {
			throw new IllegalStateException("This account already has a student ID");
		}
		this.studentId = studentId;
	}

	public void setStatus(UserStatus status) {
		this.status = Objects.requireNonNull(status, "status is required");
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
