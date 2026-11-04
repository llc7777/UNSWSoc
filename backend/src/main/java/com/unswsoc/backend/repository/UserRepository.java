package com.unswsoc.backend.repository;

import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface UserRepository extends JpaRepository<User, UUID> {

	Optional<User> findByEmail(String email);

	Optional<User> findByStudentId(String studentId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<User> findLockedById(UUID id);
}
