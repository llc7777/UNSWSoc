package com.unswsoc.backend.proof;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;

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
@Tag(name = "Voting verification", description = "A voter proves their own eligible membership before casting a ballot.")
@RestController
@RequestMapping("/societies/{societyId}/votes/{voteId}/proofs")
public class VotingProofController {

	private final VotingProofService proofs;

	public VotingProofController(VotingProofService proofs) {
		this.proofs = proofs;
	}

	@PostMapping
	@Operation(summary = "Start or resume my voting membership proof",
			description = "Requires membership eligible for this vote before its cut-off, an approved society and an open vote. The proof is "
					+ "bound to this caller and vote.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or vote does not exist in the requested scope."),
				@ApiResponse(responseCode = "409", description = "The vote is closed, the society is not approved, or the caller has already voted."),
				@ApiResponse(responseCode = "429", description = "Allocation cooldown or provider session capacity reached.",
						headers = @Header(name = "Retry-After", description = "Seconds to wait when supplied by admission control.",
								schema = @Schema(type = "integer", minimum = "1"))),
				@ApiResponse(responseCode = "503", description = "Verification is unconfigured, unavailable, or its allocation is busy.",
						headers = @Header(name = "Retry-After", description = "Present for shared provider backoff; seconds to wait.",
								schema = @Schema(type = "integer", minimum = "1")))
			})
	public ResponseEntity<MembershipProofRequest> start(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID voteId) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(proofs.start(userId, societyId, voteId));
	}

	@PostMapping("/{requestId}/result")
	@Operation(summary = "Poll my voting membership proof",
			description = "Rechecks voting eligibility. HTTP 200 carries PENDING, VERIFIED, REFUSED, EXPIRED or UNAVAILABLE; a successful proof "
					+ "authorizes a later ballot for this vote. UNAVAILABLE retries the same request; EXPIRED with PROVIDER_SESSION_LOST "
					+ "requires an explicit new proof after a provider restart. It does not cast a ballot.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The vote or caller-bound proof request does not exist."),
				@ApiResponse(responseCode = "409", description = "The vote is no longer open, the society is not approved, or the caller has already voted.")
			})
	public ResponseEntity<MembershipProofResult> result(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID voteId, @PathVariable UUID requestId) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(proofs.result(userId, societyId, voteId, requestId.toString()));
	}

	@PostMapping("/{requestId}/simulate")
	@Operation(summary = "Simulate my voting membership proof",
			description = "Simulation mode only. Uses the signed-in voter's own membership, not an arbitrary other student's membership.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "Simulation is disabled, or the vote or caller-bound proof request does not exist."),
				@ApiResponse(responseCode = "409", description = "The request is no longer unanswered, the vote is not open, the society is not approved, or the caller has already voted.")
			})
	public ResponseEntity<MembershipProofResult> simulate(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId,
			@PathVariable UUID voteId, @PathVariable UUID requestId, @Valid @RequestBody VotingSimulation body) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(proofs.simulate(userId, societyId, voteId, requestId.toString(), body.outcome()));
	}

	public record VotingSimulation(@NotNull MembershipProofService.Outcome outcome) { }
}
