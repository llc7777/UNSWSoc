package com.unswsoc.backend.repository;

import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleName;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleRepository extends JpaRepository<Role, RoleName> {
}
