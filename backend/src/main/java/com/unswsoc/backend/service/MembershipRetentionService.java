package com.unswsoc.backend.service;

import java.sql.Array;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Removes memberships that ended more than the retention period ago, keeping only a count per society and year
 * (H18CBANANA-71). A student who comes back applies again and starts a new membership.
 *
 * <p>Off unless unswsoc.retention.ended-memberships.enabled=true. A membership counts as ended when it is EXPIRED
 * (its end date) or REVOKED (when it was revoked). Memberships of a suspended society are never touched, because a
 * suspended society is frozen with everything it holds. Revoked memberships with no recorded revocation time are
 * left alone, since the time they ended is unknown. Each batch deletes the memberships and records their counts in
 * one transaction, so a failure leaves both unchanged, and a run can safely overlap another backend's run.
 */
@ConditionalOnProperty(name = "unswsoc.retention.ended-memberships.enabled", havingValue = "true")
@Service
public class MembershipRetentionService {

	private static final Logger log = LoggerFactory.getLogger(MembershipRetentionService.class);

	private static final String ENDED_AT = "CASE WHEN m.status = 'REVOKED' THEN m.revoked_at ELSE m.expires_at END";

	private final JdbcTemplate jdbc;
	private final TransactionTemplate transaction;
	private final Clock clock;
	private final int months;
	private final int batchSize;

	public MembershipRetentionService(JdbcTemplate jdbc, PlatformTransactionManager transactions, Clock clock,
			@Value("${unswsoc.retention.ended-memberships.months:12}") int months,
			@Value("${unswsoc.retention.ended-memberships.batch-size:200}") int batchSize) {
		if (months < 1 || batchSize < 1) {
			throw new IllegalArgumentException("retention months and batch size must be at least 1");
		}
		this.jdbc = jdbc;
		this.transaction = new TransactionTemplate(transactions);
		this.clock = clock;
		this.months = months;
		this.batchSize = batchSize;
	}

	/** Returns how many memberships this run removed. */
	@Scheduled(initialDelayString = "${unswsoc.retention.ended-memberships.initial-delay:PT5M}",
			fixedDelayString = "${unswsoc.retention.ended-memberships.interval:PT24H}")
	public int removeOldEndedMemberships() {
		int total = 0;
		int removed;
		do {
			Integer batch = transaction.execute(status -> removeBatch());
			removed = batch == null ? 0 : batch;
			total += removed;
		} while (removed == batchSize);
		if (total > 0) {
			// Counts only: no ids, names or societies
			log.info("event=retention_ended_memberships removed={} months={}", total, months);
		}
		return total;
	}

	private int removeBatch() {
		Timestamp cutoff = Timestamp.from(clock.instant().atZone(ZoneOffset.UTC).minusMonths(months).toInstant());
		record Due(UUID id, UUID societyId, int year) { }
		// Locks the memberships, and skips a society that is being suspended right now or a row another run holds
		List<Due> due = jdbc.query("SELECT m.id, m.society_id, "
				+ "EXTRACT(YEAR FROM (" + ENDED_AT + ") AT TIME ZONE 'UTC')::int AS ended_year "
				+ "FROM memberships m JOIN societies s ON s.id = m.society_id "
				+ "WHERE s.status <> 'SUSPENDED' AND m.status IN ('EXPIRED', 'REVOKED') AND (" + ENDED_AT + ") < ? "
				+ "ORDER BY m.id LIMIT ? FOR UPDATE OF m SKIP LOCKED FOR SHARE OF s SKIP LOCKED",
				(rs, row) -> new Due(rs.getObject("id", UUID.class), rs.getObject("society_id", UUID.class),
						rs.getInt("ended_year")),
				cutoff, batchSize);
		if (due.isEmpty()) {
			return 0;
		}
		Map<List<Object>, Integer> counts = new LinkedHashMap<>();
		List<UUID> ids = new ArrayList<>();
		for (Due membership : due) {
			ids.add(membership.id());
			counts.merge(List.of(membership.societyId(), membership.year()), 1, Integer::sum);
		}
		counts.forEach((key, count) -> jdbc.update(
				"INSERT INTO ended_membership_counts (society_id, ended_year, ended_count) VALUES (?, ?, ?) "
						+ "ON CONFLICT (society_id, ended_year) DO UPDATE "
						+ "SET ended_count = ended_membership_counts.ended_count + EXCLUDED.ended_count",
				key.get(0), key.get(1), count));
		// Credential issuance records hang off the membership, so they go with it
		delete("DELETE FROM membership_issuance_attempts WHERE job_id IN "
				+ "(SELECT id FROM membership_issuance_jobs WHERE membership_id = ANY (?))", ids);
		delete("DELETE FROM membership_issuance_jobs WHERE membership_id = ANY (?)", ids);
		delete("DELETE FROM membership_renewals WHERE membership_id = ANY (?)", ids);
		delete("DELETE FROM memberships WHERE id = ANY (?)", ids);
		return due.size();
	}

	private void delete(String sql, List<UUID> ids) {
		jdbc.update(sql, statement -> {
			Array array = statement.getConnection().createArrayOf("uuid", ids.toArray());
			statement.setArray(1, array);
		});
	}
}
