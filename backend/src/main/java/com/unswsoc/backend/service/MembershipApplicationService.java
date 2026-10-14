package com.unswsoc.backend.service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.ApplicationResponse;
import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.MembershipApplication;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.AlreadyMemberException;
import com.unswsoc.backend.exception.ApplicationAlreadyPendingException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MembershipApplicationService {

	private final MembershipApplicationRepository applications;
	private final MembershipRepository memberships;
	private final SocietyRepository societies;
	private final UserRepository users;

	public MembershipApplicationService(MembershipApplicationRepository applications,
			MembershipRepository memberships, SocietyRepository societies, UserRepository users) {
		this.applications = applications;
		this.memberships = memberships;
		this.societies = societies;
		this.users = users;
	}

	@Transactional
	public ApplicationResponse apply(UUID userId, UUID societyId) {
		// Signing in already proves a valid student credential; suspended accounts still can't apply.
		User applicant = users.findById(userId)
				.filter(user -> user.getStatus() == UserStatus.ACTIVE)
				.orElseThrow(() -> new AccessDeniedException("Only active students can apply"));
		Society society = societies.findById(societyId)
				.filter(found -> found.getStatus() == SocietyStatus.APPROVED)
				.orElseThrow(() -> new SocietyNotFoundException(societyId));

		boolean activeMember = memberships.findByUserIdAndSocietyId(userId, societyId)
				.filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE)
				.isPresent();
		if (activeMember) {
			throw new AlreadyMemberException(societyId);
		}
		if (applications.existsByApplicantIdAndSocietyIdAndStatus(userId, societyId, ApplicationStatus.PENDING)) {
			throw new ApplicationAlreadyPendingException(societyId);
		}

		try {
			return ApplicationResponse.from(applications.saveAndFlush(new MembershipApplication(
					applicant, society, ApplicationStatus.PENDING, Instant.now(), null, null)));
		} catch (DataIntegrityViolationException duplicate) {
			// Two clicks at once both passed the check above; the pending index stops the second.
			throw new ApplicationAlreadyPendingException(societyId);
		}
	}

	@Transactional(readOnly = true)
	public List<ApplicationResponse> mine(UUID userId) {
		return applications.findAllByApplicantId(userId).stream()
				.sorted(Comparator.comparing(MembershipApplication::getAppliedAt).reversed())
				.map(ApplicationResponse::from)
				.toList();
	}
}