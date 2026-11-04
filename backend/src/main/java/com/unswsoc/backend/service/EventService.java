package com.unswsoc.backend.service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.unswsoc.backend.dto.EventRequest;
import com.unswsoc.backend.dto.EventResponse;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.exception.EventHasNonMembersException;
import com.unswsoc.backend.exception.EventLockedException;
import com.unswsoc.backend.exception.EventNotFoundException;
import com.unswsoc.backend.exception.InvalidEventException;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.exception.SocietySuspendedException;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Society events (H18CBANANA-21): executives create, edit and cancel them. Registering is H18CBANANA-22. */
@Service
public class EventService {

	private static final long SIX_CHAR_MIN = 36L * 36 * 36 * 36 * 36;

	private final EventRepository events;
	private final EventRegistrationRepository registrations;
	private final SocietyRepository societies;
	private final RoleAssignmentRepository roleAssignments;
	private final MembershipRepository memberships;
	private final Clock clock;

	public EventService(EventRepository events, EventRegistrationRepository registrations,
			SocietyRepository societies, RoleAssignmentRepository roleAssignments, MembershipRepository memberships,
			Clock clock) {
		this.events = events;
		this.registrations = registrations;
		this.societies = societies;
		this.roleAssignments = roleAssignments;
		this.memberships = memberships;
		this.clock = clock;
	}

	/** An executive of the society publishes a new event. It shows on the society page straight away. */
	@Transactional
	public EventResponse create(UUID executiveId, UUID societyId, EventRequest body) {
		requireExecutive(executiveId, societyId);
		Society society = activeSociety(societies, societyId);
		validate(body);

		Event event = events.save(new Event(uniqueSlug(society, body.title()), society, body.title().trim(), "",
				body.location().trim(), body.startsAt(), body.endsAt(), body.capacity(), body.eligibility(),
				EventStatus.PUBLISHED));
		return EventResponse.from(event, 0);
	}

	/** Replaces the event's details, until it starts or is cancelled. */
	@Transactional
	public EventResponse update(UUID executiveId, UUID societyId, UUID eventId, EventRequest body) {
		requireExecutive(executiveId, societyId);
		// Society before event, the same order as registering
		activeSociety(societies, societyId);
		Event event = lockedEvent(societyId, eventId);
		requireChangeable(event);
		validate(body);
		long registered = registeredCount(event);
		if (body.capacity() < registered) {
			throw new InvalidEventException("Capacity can't be below the " + registered + " students already registered");
		}
		boolean narrowed = body.eligibility() == EventEligibility.MEMBERS_ONLY
				&& event.getEligibility() != EventEligibility.MEMBERS_ONLY;
		if (narrowed) {
			long nonMembers = registeredNonMembers(event);
			if (nonMembers > 0) {
				throw new EventHasNonMembersException(nonMembers);
			}
		}

		event.revise(body.title().trim(), body.location().trim(), body.startsAt(), body.endsAt(), body.capacity(),
				body.eligibility(), clock.instant());
		return EventResponse.from(event, registered);
	}

	/** Calls the event off before it starts. Registrations are kept, so registered students see it as cancelled. */
	@Transactional
	public EventResponse cancel(UUID executiveId, UUID societyId, UUID eventId) {
		requireExecutive(executiveId, societyId);
		activeSociety(societies, societyId);
		Event event = lockedEvent(societyId, eventId);
		// Cancelling twice (a double click, two executives at once) is not an error
		if (event.getStatus() != EventStatus.CANCELLED) {
			requireChangeable(event);
			event.cancel(clock.instant());
		}
		return EventResponse.from(event, registeredCount(event));
	}

	/**
	 * A society's events, soonest first. Drafts are never shown. A suspended society's events are still listed, so
	 * its executives can see them while changes are paused.
	 */
	@Transactional(readOnly = true)
	public List<EventResponse> list(UUID societyId) {
		societies.findById(societyId)
				.filter(society -> society.getStatus() == SocietyStatus.APPROVED
						|| society.getStatus() == SocietyStatus.SUSPENDED)
				.orElseThrow(() -> new SocietyNotFoundException(societyId));
		return events.findAllBySocietyIdOrderByStartsAtAsc(societyId).stream()
				.filter(event -> event.getStatus() != EventStatus.DRAFT)
				.map(event -> EventResponse.from(event, registeredCount(event)))
				.toList();
	}

	private Event lockedEvent(UUID societyId, UUID eventId) {
		return events.findByIdAndSocietyId(eventId, societyId).orElseThrow(() -> new EventNotFoundException(eventId));
	}

	// Check-in runs against the event once it starts, so from then on it stays as it is
	private void requireChangeable(Event event) {
		if (event.getStatus() == EventStatus.CANCELLED || !event.getStartsAt().isAfter(clock.instant())) {
			throw new EventLockedException(event.getId());
		}
	}

	private void validate(EventRequest body) {
		if (!body.endsAt().isAfter(body.startsAt())) {
			throw new InvalidEventException("The event must end after it starts");
		}
		if (!body.startsAt().isAfter(clock.instant())) {
			throw new InvalidEventException("The start time must be in the future");
		}
	}

	// Registered students who wouldn't be allowed to register for a members only event today
	private long registeredNonMembers(Event event) {
		var now = clock.instant();
		UUID societyId = event.getSociety().getId();
		return registrations.findAllByEventId(event.getId()).stream()
				.filter(registration -> registration.getStatus() == EventRegistrationStatus.REGISTERED)
				.filter(registration -> memberships.findByUserIdAndSocietyId(registration.getUser().getId(), societyId)
						.filter(membership -> VoteService.isCurrent(membership, now))
						.isEmpty())
				.count();
	}

	private long registeredCount(Event event) {
		return registrations.countByEventIdAndStatus(event.getId(), EventRegistrationStatus.REGISTERED);
	}

	/**
	 * H18CBANANA-33: a suspended society's events are paused, like its votes. The shared lock lets event changes and
	 * registrations go ahead together while a suspension waits for them, and they wait for a suspension in progress.
	 */
	static Society activeSociety(SocietyRepository societies, UUID societyId) {
		Society society = societies.findSharedById(societyId)
				.orElseThrow(() -> new SocietyNotFoundException(societyId));
		if (society.getStatus() == SocietyStatus.SUSPENDED) {
			throw new SocietySuspendedException();
		}
		if (society.getStatus() != SocietyStatus.APPROVED) {
			throw new SocietyNotFoundException(societyId);
		}
		return society;
	}

	// Checked here as well as on the controller, so the rule holds wherever the service is called from
	private void requireExecutive(UUID userId, UUID societyId) {
		if (!roleAssignments.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId)) {
			throw new NotSocietyExecutiveException();
		}
	}

	// A random tail keeps two simultaneous creations of the same title from racing for one slug
	private String uniqueSlug(Society society, String title) {
		String titleSlug = SocietyService.slugOf(title);
		String base = society.getSlug() + "-" + (titleSlug.isEmpty() ? "event" : titleSlug);
		String slug;
		do {
			String tail = Long.toString(ThreadLocalRandom.current().nextLong(SIX_CHAR_MIN, SIX_CHAR_MIN * 36), 36);
			slug = VoteService.fit(base, "-" + tail);
		} while (events.existsBySlug(slug));
		return slug;
	}
}
