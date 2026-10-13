package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SocietyRepository extends JpaRepository<Society, UUID> {

	Optional<Society> findBySlug(String slug);

	boolean existsBySlug(String slug);

	boolean existsByNameIgnoreCase(String name);

	List<Society> findAllByRequestedByIdOrderByCreatedAtDesc(UUID requestedById);

	List<Society> findAllByStatusOrderByCreatedAtAsc(SocietyStatus status);
}
