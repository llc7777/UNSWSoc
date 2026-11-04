package com.unswsoc.backend.proof;

import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The voter's wallet proof of membership before a ballot (H18CBANANA-27). */
@RestController
@RequestMapping("/societies/{societyId}/votes/{voteId}/proofs")
public class VotingProofController {

	private final VotingProofService proofs;

	public VotingProofController(VotingProofService proofs) {
		this.proofs = proofs;
	}

	@PostMapping
	@Operation(summary = "Ask the voter's wallet for their membership credential for this vote")
	public ResponseEntity<MembershipProofRequest> start(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID voteId) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(proofs.start(userId, societyId, voteId));
	}

	@PostMapping("/{requestId}/result")
	@Operation(summary = "Check whether the voter's wallet has answered")
	public ResponseEntity<MembershipProofResult> result(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID voteId, @PathVariable UUID requestId) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(proofs.result(userId, societyId, voteId, requestId.toString()));
	}

	@PostMapping("/{requestId}/simulate")
	@Operation(summary = "Test mode only: answer for the voter's own membership")
	public ResponseEntity<MembershipProofResult> simulate(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId,
			@PathVariable UUID voteId, @PathVariable UUID requestId, @Valid @RequestBody VotingSimulation body) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(proofs.simulate(userId, societyId, voteId, requestId.toString(), body.outcome()));
	}

	public record VotingSimulation(@NotNull MembershipProofService.Outcome outcome) { }
}
