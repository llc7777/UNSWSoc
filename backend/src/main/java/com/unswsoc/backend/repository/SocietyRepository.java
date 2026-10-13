package com.unswsoc.backend.repository;

import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Society;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SocietyRepository extends JpaRepository<Society, UUID> {

	Optional<Society> findBySlug(String slug);
}
