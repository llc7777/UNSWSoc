package com.unswsoc.backend.service;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.EventResponse;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Society events (H18CBANANA-21). Creating, editing and cancelling come next; registering is H18CBANANA-22. */
@Service
public class EventService {

	private final EventRepository events;
	private final EventRegistrationRepository registrations;
	private final SocietyRepository societies;

	public EventService(EventRepository events, EventRegistrationRepository registrations,
			SocietyRepository societies) {
		this.events = events;
		this.registrations = registrations;
		this.societies = societies;
	}

	/** An approved society's events, soonest first. Drafts are never shown. */
	@Transactional(readOnly = true)
	public List<EventResponse> list(UUID societyId) {
		societies.findById(societyId)
				.filter(society -> society.getStatus() == SocietyStatus.APPROVED)
				.orElseThrow(() -> new SocietyNotFoundException(societyId));
		return events.findAllBySocietyIdOrderByStartsAtAsc(societyId).stream()
				.filter(event -> event.getStatus() != EventStatus.DRAFT)
				.map(event -> EventResponse.from(event,
						registrations.countByEventIdAndStatus(event.getId(), EventRegistrationStatus.REGISTERED)))
				.toList();
	}
}
