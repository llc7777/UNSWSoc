package com.unswsoc.backend.service;

import java.util.UUID;

import com.unswsoc.backend.dto.PageResponse;
import com.unswsoc.backend.dto.SocietyDetailResponse;
import com.unswsoc.backend.dto.SocietySummaryResponse;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyCategory;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Public society directory: only approved societies are listed or shown.
@Service
public class SocietyDirectoryService {

	private static final int MAX_PAGE_SIZE = 50;

	private final SocietyRepository societies;
	private final RoleAssignmentRepository roleAssignments;

	public SocietyDirectoryService(SocietyRepository societies, RoleAssignmentRepository roleAssignments) {
		this.societies = societies;
		this.roleAssignments = roleAssignments;
	}

	@Transactional(readOnly = true)
	public PageResponse<SocietySummaryResponse> browse(String search, SocietyCategory category, int page,
			int size) {
		String term = search == null ? "" : search.trim();
		Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE),
				Sort.by("name"));
		return PageResponse.from(
				societies.search(SocietyStatus.APPROVED, category, term, pageable),
				SocietySummaryResponse::from);
	}

	@Transactional(readOnly = true)
	public SocietyDetailResponse get(UUID societyId) {
		// Pending, rejected and suspended societies look the same as missing ones.
		Society society = societies.findById(societyId)
				.filter(found -> found.getStatus() == SocietyStatus.APPROVED)
				.orElseThrow(() -> new SocietyNotFoundException(societyId));
		return SocietyDetailResponse.from(society,
				roleAssignments.findAllBySocietyIdAndRoleNameOrderByTitleAsc(societyId, RoleName.EXECUTIVE));
	}
}