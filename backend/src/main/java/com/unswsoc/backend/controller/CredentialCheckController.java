package com.unswsoc.backend.controller;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.dto.CredentialCheckResponse;
import com.unswsoc.backend.dto.PageResponse;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.service.CredentialCheckLog;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only on purpose: the log has no create, edit or delete endpoint. */
@RestController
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
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size) {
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
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size) {
		// The society comes from the path, which requireExecutiveOf just checked, never from a query parameter.
		return log.search(new CredentialCheckLog.Filter(action, result, societyId, eventId, userId, from, to),
				page, size);
	}
}
