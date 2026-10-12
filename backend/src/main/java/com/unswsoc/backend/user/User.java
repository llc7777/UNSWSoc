package com.unswsoc.backend.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Stores only what the STUDENT_SIGN_IN disclosure profile provides, plus the portal role. */
@Entity
@Table(name = "users")
public class User {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "student_id", nullable = false, unique = true)
	private String studentId;

	@Enumerated(EnumType.STRING)
	@Column(name = "global_role", nullable = false, length = 16)
	private GlobalRole globalRole = GlobalRole.STUDENT;

	protected User() {}

	public User(String studentId) {
		this.studentId = studentId;
	}

	public Long getId() { return id; }
	public String getStudentId() { return studentId; }
	public GlobalRole getGlobalRole() { return globalRole; }
	public void setGlobalRole(GlobalRole globalRole) { this.globalRole = globalRole; }
}
