package com.unswsoc.backend.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Probably exists from H18CBANANA-1/2; the new part is globalRole. */
@Entity
@Table(name = "users")
public class User {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "student_id", nullable = false, unique = true)
	private String studentId;

	@Column(name = "display_name", nullable = false)
	private String displayName;

	@Enumerated(EnumType.STRING)
	@Column(name = "global_role", nullable = false, length = 16)
	private GlobalRole globalRole = GlobalRole.STUDENT;

	protected User() {}

	public User(String studentId, String displayName) {
		this.studentId = studentId;
		this.displayName = displayName;
	}

	public Long getId() { return id; }
	public String getStudentId() { return studentId; }
	public String getDisplayName() { return displayName; }
	public GlobalRole getGlobalRole() { return globalRole; }
	public void setGlobalRole(GlobalRole globalRole) { this.globalRole = globalRole; }
}
