package com.unswsoc.backend.service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.unswsoc.backend.dto.MyDataResponse;
import com.unswsoc.backend.dto.MyDataResponse.Kind;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.User;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Reads what the portal stores about one account, for that account's own dashboard. */
@Service
public class MyDataService {

	/** Sign-in gives new accounts a random undeliverable address; it is not the student's email. */
	private static final String PLACEHOLDER_EMAIL_DOMAIN = "@unsw.invalid";

	/** One count per kind of record that points at the account. */
	private static final Map<Kind, String> COUNTS = Map.of(
			Kind.MEMBERSHIPS, "select count(m) from Membership m where m.user.id = :user",
			Kind.MEMBERSHIP_APPLICATIONS, "select count(a) from MembershipApplication a where a.applicant.id = :user",
			Kind.MEMBERSHIP_RENEWALS, "select count(r) from MembershipRenewal r where r.membership.user.id = :user",
			Kind.SOCIETY_REQUESTS, "select count(s) from Society s where s.requestedBy.id = :user",
			Kind.EVENT_REGISTRATIONS, "select count(r) from EventRegistration r where r.user.id = :user",
			Kind.EVENT_ATTENDANCE, "select count(a) from AttendanceRecord a where a.user.id = :user",
			Kind.VOTE_PARTICIPATIONS, "select count(p) from VoteParticipation p where p.user.id = :user",
			Kind.CREDENTIAL_RESULTS, "select count(v) from CredentialVerificationResult v where v.user.id = :user",
			Kind.CREDENTIAL_CHECK_LOG, "select count(c) from CredentialCheck c where c.userId = :user");

	private final EntityManager entities;

	public MyDataService(EntityManager entities) {
		this.entities = entities;
	}

	@Transactional(readOnly = true)
	public MyDataResponse forUser(UUID userId) {
		User user = entities.find(User.class, userId);
		if (user == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found");
		}
		String email = user.getEmail().endsWith(PLACEHOLDER_EMAIL_DOMAIN) ? null : user.getEmail();
		var account = new MyDataResponse.Account(user.getDisplayName(), user.getStudentId(), email,
				user.getStatus(), user.getCreatedAt());
		List<MyDataResponse.Records> records = Arrays.stream(Kind.values())
				.map(kind -> new MyDataResponse.Records(kind, count(kind, userId)))
				.toList();
		return new MyDataResponse(account, roles(userId), records);
	}

	private long count(Kind kind, UUID userId) {
		return entities.createQuery(COUNTS.get(kind), Long.class).setParameter("user", userId).getSingleResult();
	}

	private List<MyDataResponse.Role> roles(UUID userId) {
		return entities.createQuery("""
				select ra.role.name, s.name, ra.title from RoleAssignment ra left join ra.society s
				where ra.user.id = :user order by ra.role.name, s.name""", Object[].class)
				.setParameter("user", userId)
				.getResultList().stream()
				.map(row -> new MyDataResponse.Role((RoleName) row[0], (String) row[1], (String) row[2]))
				.toList();
	}
}
