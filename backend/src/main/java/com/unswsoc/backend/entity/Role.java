package com.unswsoc.backend.entity;

import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "roles")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Role {

	@Id
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private RoleName name;

	public Role(RoleName name) {
		this.name = Objects.requireNonNull(name, "name is required");
	}
}
