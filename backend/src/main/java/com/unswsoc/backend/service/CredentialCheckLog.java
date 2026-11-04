package com.unswsoc.backend.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import com.unswsoc.backend.config.RequestIdFilter;
import com.unswsoc.backend.dto.CredentialCheckResponse;
import com.unswsoc.backend.dto.PageResponse;
import com.unswsoc.backend.entity.CredentialCheck;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.repository.CredentialCheckRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The credential check log (Storyboard: disputes about attendance or votes). Every feature that verifies a
 * credential calls record once per check, passed or refused. Callers pass the outcome and a reason code only,
 * so claim values cannot reach the log.
 */
@Service
public class CredentialCheckLog {

	/** The reason stored for a check that passed. */
	public static final String VERIFIED = "VERIFIED";

	/** The reason stored when a caller supplies none, or something that is not a plain code. */
	public static final String UNKNOWN = "UNKNOWN";

	private static final int MAX_PAGE_SIZE = 200;
	private static final Pattern REASON_CODE = Pattern.compile("[A-Z0-9_]{1,60}");
	private static final Logger log = LoggerFactory.getLogger(CredentialCheckLog.class);

	private final CredentialCheckRepository checks;
	private final Clock clock;
	private final TransactionTemplate separateTransaction;

	public CredentialCheckLog(CredentialCheckRepository checks, Clock clock, PlatformTransactionManager transactions) {
		this.checks = checks;
		this.clock = clock;
		this.separateTransaction = new TransactionTemplate(transactions);
		this.separateTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	/**
	 * Appends one entry in its own transaction, so a refusal that rolls back the caller's work is still
	 * logged. Failing to write the log never blocks the check itself (a student must still be able to sign
	 * in); it is reported as an error line instead. The transaction is opened inside the try, because a
	 * failed insert only surfaces when it commits.
	 */
	public void record(CredentialCheckAction action, CredentialCheckResult result, String reason,
			UUID userId, UUID societyId, UUID eventId) {
		// Only a short code of capitals, digits and underscores is stored. Anything else, such as free text from
		// a remote service, is replaced, so it can neither overflow the column nor carry a claim value. The same
		// code is what the failure line reports, so a rejected write never echoes the original text.
		String code = reason != null && REASON_CODE.matcher(reason).matches() ? reason : UNKNOWN;
		try {
			var check = new CredentialCheck(clock.instant(), action, result, code, userId, societyId, eventId,
					RequestIdFilter.current());
			separateTransaction.executeWithoutResult(status -> checks.save(check));
		} catch (RuntimeException e) {
			log.error("event=credential_check_log_failed action={} result={} reason={}", action, result, code, e);
		}
	}

	/** Newest first. A null filter matches everything; societyId set to the caller's society scopes an executive. */
	@Transactional(readOnly = true)
	public PageResponse<CredentialCheckResponse> search(Filter filter, int page, int size) {
		var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
				// id breaks ties, so entries sharing a timestamp keep one order from page to page.
				Sort.by(Sort.Direction.DESC, "checkedAt").and(Sort.by(Sort.Direction.DESC, "id")));
		return PageResponse.from(checks.findAll(filter.toSpecification(), pageable), CredentialCheckResponse::from);
	}

	/** All fields optional; from is inclusive and to is exclusive. */
	public record Filter(CredentialCheckAction action, CredentialCheckResult result, UUID societyId,
			UUID eventId, UUID userId, Instant from, Instant to) {

		Specification<CredentialCheck> toSpecification() {
			return (root, query, cb) -> {
				List<Predicate> all = new ArrayList<>();
				if (action != null) {
					all.add(cb.equal(root.get("action"), action));
				}
				if (result != null) {
					all.add(cb.equal(root.get("result"), result));
				}
				if (societyId != null) {
					all.add(cb.equal(root.get("societyId"), societyId));
				}
				if (eventId != null) {
					all.add(cb.equal(root.get("eventId"), eventId));
				}
				if (userId != null) {
					all.add(cb.equal(root.get("userId"), userId));
				}
				if (from != null) {
					all.add(cb.greaterThanOrEqualTo(root.get("checkedAt"), from));
				}
				if (to != null) {
					all.add(cb.lessThan(root.get("checkedAt"), to));
				}
				return cb.and(all.toArray(Predicate[]::new));
			};
		}
	}
}
