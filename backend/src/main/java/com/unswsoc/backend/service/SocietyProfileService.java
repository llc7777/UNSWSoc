package com.unswsoc.backend.service;

import java.util.UUID;

import com.unswsoc.backend.dto.SocietyDetailResponse;
import com.unswsoc.backend.dto.UpdateSocietyProfileRequest;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SocietyProfileService {

	private final SocietyRepository societies;
	private final RoleAssignmentRepository assignments;

	public SocietyProfileService(SocietyRepository societies, RoleAssignmentRepository assignments) {
		this.societies = societies;
		this.assignments = assignments;
	}

	@Transactional(readOnly = true)
	public SocietyDetailResponse get(UUID userId, UUID societyId) {
		return response(editableSociety(userId, societyId, false));
	}

	@Transactional
	public SocietyDetailResponse update(UUID userId, UUID societyId, UpdateSocietyProfileRequest request) {
		Society society = editableSociety(userId, societyId, true);
		society.updateProfile(request.description().trim(), request.category(),
				request.links().stream().map(link -> link.toEntity()).toList());
		return response(society);
	}

	private Society editableSociety(UUID userId, UUID societyId, boolean lockForUpdate) {
		// Check the current assignment even when the service is called outside its controller.
		if (!assignments.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId)) {
			throw new NotSocietyExecutiveException();
		}
		return (lockForUpdate ? societies.findByIdForProfileUpdate(societyId) : societies.findById(societyId))
				.filter(society -> society.getStatus() == SocietyStatus.APPROVED)
				.orElseThrow(() -> new SocietyNotFoundException(societyId));
	}

	private SocietyDetailResponse response(Society society) {
		return SocietyDetailResponse.from(society,
				assignments.findAllBySocietyIdAndRoleNameOrderByTitleAsc(society.getId(), RoleName.EXECUTIVE));
	}
}
