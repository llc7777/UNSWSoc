package com.unswsoc.backend.society;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SocietyRepository extends JpaRepository<Society, Long> {

	boolean existsByNameIgnoreCase(String name);

	List<Society> findByRequestedByOrderByRequestedAtDesc(Long requestedBy);

	List<Society> findByStatusOrderByRequestedAtAsc(SocietyStatus status);
}
