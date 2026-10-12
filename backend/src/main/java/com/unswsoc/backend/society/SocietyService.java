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
}
