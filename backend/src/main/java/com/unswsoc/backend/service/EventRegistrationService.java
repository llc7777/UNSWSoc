package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.EventResponse;
import com.unswsoc.backend.dto.MyEventResponse;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventRegistration;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.exception.AlreadyRegisteredException;
import com.unswsoc.backend.exception.EventFullException;
import com.unswsoc.backend.exception.EventLockedException;
import com.unswsoc.backend.exception.EventNotFoundException;
import com.unswsoc.backend.exception.NotActiveMemberException;
import com.unswsoc.backend.exception.NotRegisteredException;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Students register for events. Members-only events take the society's active members; the rest take any
 * signed-in student. Registered students see their events, and any changes, on their dashboard.
 */
@Service
public class EventRegistrationService {

	private final EventRepository events;
	private final EventRegistrationRepository registrations;
	private final MembershipRepository memberships;
	private final UserRepository users;
	private final SocietyRepository societies;
	private final Clock clock;

	public EventRegistrationService(EventRepository events, EventRegistrationRepository registrations,
			MembershipRepository memberships, UserRepository users, SocietyRepository societies, Clock clock) {
		this.events = events;
		this.registrations = registrations;
		this.memberships = memberships;
		this.users = users;
		this.societies = societies;
		this.clock = clock;
	}

	@Transactional
	public EventResponse register(UUID userId, UUID societyId, UUID eventId) {
		// A suspended society's events take no registrations
		EventService.activeSociety(societies, societyId);
		// Locked, so two students can't both take the last place, and an edit or cancel waits for this
		Event event = events.findByIdAndSocietyId(eventId, societyId)
				.orElseThrow(() -> new EventNotFoundException(eventId));
		// Read after the locks: waiting behind an edit or another registration can take us past the start
		Instant now = clock.instant();
		if (event.getStatus() != EventStatus.PUBLISHED || !event.getStartsAt().isAfter(now)) {
			throw new EventLockedException(eventId);
		}
		if (event.getEligibility() == EventEligibility.MEMBERS_ONLY && !isActiveMember(userId, societyId, now)) {
			throw new NotActiveMemberException();
		}

		var existing = registrations.findByEventIdAndUserId(eventId, userId);
		if (existing.filter(r -> r.getStatus() == EventRegistrationStatus.REGISTERED).isPresent()) {
			throw new AlreadyRegisteredException();
		}
		long taken = registeredCount(event);
		if (taken >= event.getCapacity()) {
			throw new EventFullException(eventId);
		}

		if (existing.isPresent()) {
			existing.get().registerAgain(now);
		} else {
			User user = users.findById(userId).orElseThrow();
			registrations.save(new EventRegistration(user, event, EventRegistrationStatus.REGISTERED, now));
		}
		return EventResponse.from(event, taken + 1);
	}

	/**
	 * The student drops out of an event and their place is released. Allowed until the event starts, and for an event
	 * the society cancelled, so it can be cleared from the dashboard. Allowed while the society is suspended too, since
	 * freeing a place changes nothing the suspension protects. Cancelling twice is not an error.
	 */
	@Transactional
	public EventResponse cancel(UUID userId, UUID societyId, UUID eventId) {
		// The same lock as registering, so a freed place and a new registration are counted one at a time
		Event event = events.findByIdAndSocietyId(eventId, societyId)
				.orElseThrow(() -> new EventNotFoundException(eventId));
		EventRegistration registration = registrations.findByEventIdAndUserId(eventId, userId)
				.orElseThrow(NotRegisteredException::new);
		if (registration.getStatus() == EventRegistrationStatus.REGISTERED) {
			if (event.getStatus() != EventStatus.CANCELLED && !event.getStartsAt().isAfter(clock.instant())) {
				throw new EventLockedException(eventId);
			}
			registration.cancel();
			registrations.flush();
		}
		return EventResponse.from(event, registeredCount(event));
	}

	/** The events this student registered for that haven't ended, cancelled ones included, soonest first. */
	@Transactional(readOnly = true)
	public List<MyEventResponse> mine(UUID userId) {
		Instant now = clock.instant();
		return registrations.findAllByUserIdAndStatus(userId, EventRegistrationStatus.REGISTERED).stream()
				.filter(registration -> registration.getEvent().getEndsAt().isAfter(now))
				.filter(registration -> registration.getEvent().getStatus() != EventStatus.DRAFT)
				.map(MyEventResponse::from)
				.sorted(Comparator.comparing(MyEventResponse::startsAt))
				.toList();
	}

	private boolean isActiveMember(UUID userId, UUID societyId, Instant now) {
		return memberships.findByUserIdAndSocietyId(userId, societyId)
				.filter(membership -> membership.isCurrentAt(now))
				.isPresent();
	}

	private long registeredCount(Event event) {
		return registrations.countByEventIdAndStatus(event.getId(), EventRegistrationStatus.REGISTERED);
	}
}
