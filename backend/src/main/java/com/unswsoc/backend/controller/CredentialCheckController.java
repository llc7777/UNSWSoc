package com.unswsoc.backend.controller;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.dto.CredentialCheckResponse;
import com.unswsoc.backend.dto.PageResponse;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.service.CredentialCheckLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Read-only on purpose: the log has no create, edit or delete endpoint. */
@RestController
@Tag(name = "Credential check audit", description = "Read-only outcome metadata, scoped by the caller's role")
public class CredentialCheckController {

	private final CredentialCheckLog log;

	public CredentialCheckController(CredentialCheckLog log) {
		this.log = log;
	}

	@GetMapping("/admin/credential-checks")
	@PreAuthorize("hasRole('ADMIN')")
	@Operation(summary = "Search the credential check log, newest first (admins see every society)")
	public PageResponse<CredentialCheckResponse> all(
			@RequestParam(required = false) CredentialCheckAction action,
			@RequestParam(required = false) CredentialCheckResult result,
			@RequestParam(required = false) UUID societyId,
			@RequestParam(required = false) UUID eventId,
			@RequestParam(required = false) UUID userId,
			@Parameter(description = "Inclusive ISO-8601 start instant; must precede to when both are supplied")
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
			@Parameter(description = "Exclusive ISO-8601 end instant; must follow from when both are supplied")
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
			@Parameter(description = "Zero-based page number; omitted or empty values default to 0")
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@Parameter(description = "Page size from 1 to 200; omitted or empty values default to 50")
			@RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
		validateRange(from, to);
		return log.search(new CredentialCheckLog.Filter(action, result, societyId, eventId, userId, from, to),
				page, size);
	}

	@GetMapping("/executive/societies/{societyId}/credential-checks")
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Search the credential check log for one society (its executives only)")
	public PageResponse<CredentialCheckResponse> forSociety(
			@PathVariable UUID societyId,
			@RequestParam(required = false) CredentialCheckAction action,
			@RequestParam(required = false) CredentialCheckResult result,
			@RequestParam(required = false) UUID eventId,
			@RequestParam(required = false) UUID userId,
			@Parameter(description = "Inclusive ISO-8601 start instant; must precede to when both are supplied")
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
			@Parameter(description = "Exclusive ISO-8601 end instant; must follow from when both are supplied")
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
			@Parameter(description = "Zero-based page number; omitted or empty values default to 0")
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@Parameter(description = "Page size from 1 to 200; omitted or empty values default to 50")
			@RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
		validateRange(from, to);
		// The society comes from the path, which requireExecutiveOf just checked, never from a query parameter.
		return log.search(new CredentialCheckLog.Filter(action, result, societyId, eventId, userId, from, to),
				page, size);
	}

	private static void validateRange(Instant from, Instant to) {
		if (from != null && to != null && !from.isBefore(to)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
	}
}
