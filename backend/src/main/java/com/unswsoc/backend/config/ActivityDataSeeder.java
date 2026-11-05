package com.unswsoc.backend.config;

import java.time.Instant;
import java.util.Optional;

import com.unswsoc.backend.entity.AttendanceRecord;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventRegistration;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteBallot;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteParticipation;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.repository.AttendanceRecordRepository;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteParticipationRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.springframework.stereotype.Component;

@Component
public class ActivityDataSeeder {

	private static final Instant CHESS_START = Instant.parse("2026-01-10T09:00:00Z");
	private static final Instant CHESS_END = Instant.parse("2026-01-10T11:00:00Z");
	private static final Instant CHESS_REGISTRATION = Instant.parse("2026-01-09T09:00:00Z");
	private static final Instant CHESS_CHECK_IN = Instant.parse("2026-01-10T09:15:00Z");
	private static final Instant CHESS_VOTE_OPEN = Instant.parse("2026-01-05T00:00:00Z");
	private static final Instant CHESS_VOTE_CLOSE = Instant.parse("2026-01-08T00:00:00Z");
	private static final Instant CHESS_BALLOT = Instant.parse("2026-01-06T09:00:00Z");
	// A deliberately long-running mock event lets the door workflow be demonstrated without changing business clocks.
	private static final Instant CHECK_IN_DEMO_START = Instant.parse("2026-01-01T00:00:00Z");
	private static final Instant CHECK_IN_DEMO_END = Instant.parse("2030-12-31T12:59:59Z");
	private static final Instant CODING_START = Instant.parse("2026-11-20T09:00:00Z");
	private static final Instant CODING_END = Instant.parse("2026-11-20T11:00:00Z");
	private static final Instant CODING_REGISTRATION = Instant.parse("2026-10-10T08:00:00Z");
	private static final Instant CODING_VOTE_OPEN = Instant.parse("2026-10-01T00:00:00Z");
	private static final Instant CODING_VOTE_CLOSE = Instant.parse("2026-12-01T00:00:00Z");
	private static final Instant CODING_BALLOT = Instant.parse("2026-10-10T09:00:00Z");

	private final UserRepository users;
	private final SocietyRepository societies;
	private final MembershipRepository memberships;
	private final EventRepository events;
	private final EventRegistrationRepository registrations;
	private final AttendanceRecordRepository attendanceRecords;
	private final VoteRepository votes;
	private final VoteOptionRepository voteOptions;
	private final VoteBallotRepository ballots;
	private final VoteParticipationRepository participations;
	private final CredentialVerificationResultRepository verifications;

	public ActivityDataSeeder(UserRepository users, SocietyRepository societies,
			MembershipRepository memberships, EventRepository events,
			EventRegistrationRepository registrations, AttendanceRecordRepository attendanceRecords,
			VoteRepository votes, VoteOptionRepository voteOptions, VoteBallotRepository ballots,
			VoteParticipationRepository participations, CredentialVerificationResultRepository verifications) {
		this.users = users;
		this.societies = societies;
		this.memberships = memberships;
		this.events = events;
		this.registrations = registrations;
		this.attendanceRecords = attendanceRecords;
		this.votes = votes;
		this.voteOptions = voteOptions;
		this.ballots = ballots;
		this.participations = participations;
		this.verifications = verifications;
	}

	// The guarded DataSeeder runner invokes this helper within its transaction.
	public void seed() {
		User alice = users.findByEmail("alice.student@example.test").orElseThrow();
		User bob = users.findByEmail("bob.student@example.test").orElseThrow();
		User emma = users.findByEmail("emma.executive@example.test").orElseThrow();
		Society chess = societies.findBySlug("chess").orElseThrow();
		Society coding = societies.findBySlug("coding").orElseThrow();
		seedChessActivities(alice, emma, chess);
		seedCodingActivities(bob, coding);
	}

	private void seedChessActivities(User alice, User emma, Society chess) {
		seedEvent("chess-check-in-demo", chess, "Chess Check-in Demo", "Mock campus entrance",
				CHECK_IN_DEMO_START, CHECK_IN_DEMO_END, EventStatus.PUBLISHED);
		Event social = seedEvent("chess-social", chess, "Chess Social", "Mock campus room C1",
				CHESS_START, CHESS_END, EventStatus.COMPLETED);
		seedRegistration(alice, social, CHESS_REGISTRATION)
				.ifPresent(registration -> seedAttendance(registration, CHESS_CHECK_IN));
		seedRegistration(emma, social, CHESS_REGISTRATION)
				.ifPresent(registration -> seedAttendance(registration, CHESS_CHECK_IN.plusSeconds(300)));

		Vote activity = seedVote("chess-activity", chess, "Chess Activity Vote",
				CHESS_VOTE_OPEN, CHESS_VOTE_CLOSE, VoteStatus.CLOSED);
		VoteOption tournament = seedOption(activity, "Friendly tournament", 1);
		VoteOption workshop = seedOption(activity, "Beginner workshop", 2);
		seedBallot(alice, tournament, CHESS_BALLOT);
		seedBallot(emma, workshop, CHESS_BALLOT.plusSeconds(900));
	}

	private void seedCodingActivities(User bob, Society coding) {
		Event workshop = seedEvent("coding-workshop", coding, "Coding Workshop", "Mock campus room C2",
				CODING_START, CODING_END, EventStatus.PUBLISHED);
		seedRegistration(bob, workshop, CODING_REGISTRATION);

		Vote topic = seedVote("coding-workshop-topic", coding, "Coding Workshop Vote",
				CODING_VOTE_OPEN, CODING_VOTE_CLOSE, VoteStatus.OPEN);
		VoteOption webDevelopment = seedOption(topic, "Web development", 1);
		seedOption(topic, "Algorithms", 2);
		seedBallot(bob, webDevelopment, CODING_BALLOT);
	}

	private Event seedEvent(String slug, Society society, String title, String location,
			Instant startsAt, Instant endsAt, EventStatus status) {
		return events.findBySlug(slug).orElseGet(() -> events.save(new Event(slug, society, title,
				"Mock event for local development and demos.", location, startsAt, endsAt, 50,
				EventEligibility.MEMBERS_ONLY, status)));
	}

	private Optional<EventRegistration> seedRegistration(User user, Event event, Instant registeredAt) {
		Optional<EventRegistration> existing = registrations.findByEventIdAndUserId(event.getId(), user.getId());
		if (existing.isPresent()) {
			return existing;
		}
		if (!allowsParticipation(event) || registeredAt.isAfter(event.getEndsAt())
				|| !hasActiveMembership(user, event.getSociety(), registeredAt)) {
			return Optional.empty();
		}
		return Optional.of(registrations.save(new EventRegistration(user, event,
				EventRegistrationStatus.REGISTERED, registeredAt)));
	}

	private void seedAttendance(EventRegistration registration, Instant checkedInAt) {
		Event event = registration.getEvent();
		User user = registration.getUser();
		if (attendanceRecords.findByEventIdAndUserId(event.getId(), user.getId()).isPresent()) {
			return;
		}
		if (registration.getStatus() != EventRegistrationStatus.REGISTERED || !allowsParticipation(event)
				|| checkedInAt.isBefore(event.getStartsAt()) || !checkedInAt.isBefore(event.getEndsAt())
				|| !hasActiveMembership(user, event.getSociety(), checkedInAt)) {
			return;
		}
		CredentialVerificationResult verification = seedActivityVerification(user,
				VerificationPurpose.EVENT_CHECK_IN, checkedInAt);
		attendanceRecords.save(new AttendanceRecord(event, user, verification, checkedInAt));
	}

	private Vote seedVote(String slug, Society society, String title, Instant opensAt,
			Instant closesAt, VoteStatus status) {
		return votes.findBySlug(slug).orElseGet(() -> votes.save(new Vote(slug, society, title,
				"Mock vote for local development and demos.", opensAt, closesAt, opensAt, status)));
	}

	private VoteOption seedOption(Vote vote, String label, int position) {
		return voteOptions.findByVoteIdAndPosition(vote.getId(), position)
				.orElseGet(() -> voteOptions.save(new VoteOption(vote, label, position)));
	}

	private void seedBallot(User user, VoteOption option, Instant castAt) {
		Vote vote = option.getVote();
		if (participations.findByVoteIdAndUserId(vote.getId(), user.getId()).isPresent()) {
			return;
		}
		if ((vote.getStatus() != VoteStatus.OPEN && vote.getStatus() != VoteStatus.CLOSED)
				|| castAt.isBefore(vote.getOpensAt()) || !castAt.isBefore(vote.getClosesAt())
				|| !hasActiveMembership(user, vote.getSociety(), castAt)) {
			return;
		}
		CredentialVerificationResult verification = seedActivityVerification(user,
				VerificationPurpose.VOTING_ELIGIBILITY, castAt);
		participations.save(new VoteParticipation(vote, user, verification));
		ballots.save(new VoteBallot(option));
	}

	private CredentialVerificationResult seedActivityVerification(User user, VerificationPurpose purpose,
			Instant verifiedAt) {
		// Only a missing attendance or ballot creates its own minimal verification outcome.
		return verifications.save(new CredentialVerificationResult(user, null, purpose,
				VerificationStatus.VALID, verifiedAt));
	}

	private boolean allowsParticipation(Event event) {
		return event.getStatus() == EventStatus.PUBLISHED || event.getStatus() == EventStatus.COMPLETED;
	}

	private boolean hasActiveMembership(User user, Society society, Instant activityAt) {
		if (user.getStatus() != UserStatus.ACTIVE || society.getStatus() != SocietyStatus.APPROVED) {
			return false;
		}
		return memberships.findByUserIdAndSocietyId(user.getId(), society.getId())
				.filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE)
				.filter(membership -> !membership.getJoinedAt().isAfter(activityAt))
				.filter(membership -> membership.getExpiresAt() == null
						|| membership.getExpiresAt().isAfter(activityAt))
				.isPresent();
	}
}
