package com.unswsoc.backend.entity;

import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Check;

@Entity
// Parentheses force Hibernate to generate an index with PostgreSQL's NULLS NOT DISTINCT option.
@Table(name = "role_assignments", indexes = @Index(name = "uk_role_assignment_scope",
		columnList = "user_id, role_name, (society_id)", unique = true, options = "NULLS NOT DISTINCT"))
@Check(constraints = "(role_name = 'EXECUTIVE' AND society_id IS NOT NULL) "
		+ "OR (role_name IN ('STUDENT', 'ADMIN') AND society_id IS NULL)")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RoleAssignment {

	/** The executive title that can never be left empty: the last one stays until another is assigned. */
	public static final String PRESIDENT_TITLE = "President";

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private User user;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "role_name", referencedColumnName = "name", nullable = false)
	private Role role;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "society_id")
	private Society society;

	// Public executive title such as "President", only executive assignments have one.
	@Column(length = 50)
	private String title;

	public RoleAssignment(User user, Role role, Society society) {
		this(user, role, society, null);
	}

	public RoleAssignment(User user, Role role, Society society, String title) {
		this.user = Objects.requireNonNull(user, "user is required");
		this.role = Objects.requireNonNull(role, "role is required");
		this.society = society;
		this.title = title;
		validateScope();
	}

	/** Whether this is a President assignment. The title is compared ignoring case, as it always was. */
	public boolean isPresident() {
		return PRESIDENT_TITLE.equalsIgnoreCase(title);
	}

	// PostgreSQL treats NULL scopes as equal in the unique index above.
	@PrePersist
	@PreUpdate
	private void validateScope() {
		if ((role.getName() == RoleName.EXECUTIVE) != (society != null)) {
			throw new IllegalArgumentException("Only EXECUTIVE assignments require a society");
		}
		if (title != null && role.getName() != RoleName.EXECUTIVE) {
			throw new IllegalArgumentException("Only EXECUTIVE assignments can have a title");
		}
	}
}