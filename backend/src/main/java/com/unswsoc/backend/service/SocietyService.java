package com.unswsoc.backend.service;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateSocietyRequest;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.exception.DuplicateSocietyException;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SocietyService {

	private final SocietyRepository societies;
	private final UserRepository users;

	public SocietyService(SocietyRepository societies, UserRepository users) {
		this.societies = societies;
		this.users = users;
	}

	@Transactional
	public Society request(UUID userId, CreateSocietyRequest body) {
		User requester = users.findById(userId)
				.orElseThrow(() -> new AccessDeniedException("Unknown user"));
		String name = body.name().trim();
		String slug = slugOf(name);
		if (societies.existsByNameIgnoreCase(name) || societies.existsBySlug(slug)) {
			throw new DuplicateSocietyException(name);
		}
		return societies.save(new Society(slug, name, body.description().trim(), requester));
	}

	@Transactional(readOnly = true)
	public List<Society> requestsBy(UUID userId) {
		return societies.findAllByRequestedByIdOrderByCreatedAtDesc(userId);
	}

	static String slugOf(String name) {
		return name.toLowerCase(Locale.ROOT)
				.replaceAll("[^a-z0-9]+", "-")
				.replaceAll("(^-+|-+$)", "");
	}
}
