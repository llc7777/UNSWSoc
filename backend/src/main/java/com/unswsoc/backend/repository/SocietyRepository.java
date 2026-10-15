package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import com.unswsoc.backend.entity.SocietyCategory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SocietyRepository extends JpaRepository<Society, UUID> {

	Optional<Society> findBySlug(String slug);

	boolean existsBySlug(String slug);

	boolean existsByNameIgnoreCase(String name);

	List<Society> findAllByRequestedByIdOrderByCreatedAtDesc(UUID requestedById);

	List<Society> findAllByStatusOrderByCreatedAtAsc(SocietyStatus status);

	// An empty search matches every name; a null category means all categories.
	@Query("""
			SELECT s FROM Society s
			WHERE s.status = :status
			AND (:category IS NULL OR s.category = :category)
			AND LOWER(s.name) LIKE LOWER(CONCAT('%', :search, '%'))
			""")
	Page<Society> search(@Param("status") SocietyStatus status,
			@Param("category") SocietyCategory category,
			@Param("search") String search,
			Pageable pageable);
}
