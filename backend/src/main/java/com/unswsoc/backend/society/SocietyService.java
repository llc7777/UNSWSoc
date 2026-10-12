package com.unswsoc.backend.society;

import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SocietyService {

	private final SocietyRepository societies;
	private final Clock clock;

	public SocietyService(SocietyRepository societies, Clock clock) {
		this.societies = societies;
		this.clock = clock;
	}

	@Transactional
	public Society request(Long studentId, SocietyRequestBody body) {
		String name = body.name().trim();
		if (societies.existsByNameIgnoreCase(name)) {
			throw new SocietyNameTakenException(name);
		}
		return societies.save(new Society(
				name, body.description().trim(), body.category().trim(), studentId, clock.instant()));
	}

	@Transactional(readOnly = true)
	public List<Society> requestsBy(Long studentId) {
		return societies.findByRequestedByOrderByRequestedAtDesc(studentId);
	}

	@Transactional(readOnly = true)
	public List<Society> pending() {
		return societies.findByStatusOrderByRequestedAtAsc(SocietyStatus.PENDING);
	}

	@Transactional
	public Society approve(Long adminId, Long societyId) {
		Society society = pendingSociety(societyId);
		society.approve(adminId, clock.instant());
		return society;
	}

	@Transactional
	public Society reject(Long adminId, Long societyId, String reason) {
		Society society = pendingSociety(societyId);
		society.reject(adminId, clock.instant(), reason.trim());
		return society;
	}

	private Society pendingSociety(Long societyId) {
		Society society = societies.findById(societyId)
				.orElseThrow(() -> new SocietyNotFoundException(societyId));
		if (society.getStatus() != SocietyStatus.PENDING) {
			throw new SocietyAlreadyDecidedException(societyId, society.getStatus());
		}
		return society;
	}
}
