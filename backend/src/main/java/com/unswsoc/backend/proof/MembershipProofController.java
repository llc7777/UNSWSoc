package com.unswsoc.backend.proof;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Membership verification", description = "Society executives request minimal membership proofs from a student's wallet.")
@RestController
@RequestMapping("/societies/{societyId}/membership-proofs")
public class MembershipProofController {
    private final MembershipProofService proofs;

    public MembershipProofController(MembershipProofService proofs) {
        this.proofs = proofs;
    }

    @PostMapping
    @Operation(summary = "Start or resume a society membership proof",
            description = "Only executives of this approved society. Returns a short-lived wallet handoff; does not store raw credentials. "
                    + "Reuses the caller's live allocation.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "429", description = "Allocation cooldown or provider session capacity reached.",
                        headers = @Header(name = "Retry-After", description = "Seconds to wait when supplied by admission control.",
                                schema = @Schema(type = "integer", minimum = "1"))),
                @ApiResponse(responseCode = "503", description = "Verification is unconfigured, unavailable, or its allocation is busy.",
                        headers = @Header(name = "Retry-After", description = "Present for shared provider backoff; seconds to wait.",
                                schema = @Schema(type = "integer", minimum = "1")))
            })
    public ResponseEntity<MembershipProofRequest> start(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(proofs.start(user, societyId));
    }

    @PostMapping("/{requestId}/result")
    @Operation(summary = "Poll my society membership proof",
            description = "Only the executive who owns this society-scoped request. HTTP 200 carries a domain status: PENDING, VERIFIED, "
                    + "REFUSED, EXPIRED or UNAVAILABLE. UNAVAILABLE retries the same request; EXPIRED with PROVIDER_SESSION_LOST requires "
                    + "an explicit new check after a provider restart. Neither outcome proves a credential refusal.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "No credential request belongs to this caller and context.")
            })
    public ResponseEntity<MembershipProofResult> result(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID requestId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(proofs.result(user, societyId, requestId.toString()));
    }

    @PostMapping("/{requestId}/simulate")
    @Operation(summary = "Simulate an answer to my membership proof",
            description = "Only this society's executive who owns the request; simulation mode only. Supplies a mock membership reference and "
                    + "outcome, then returns the ordinary proof result.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "Simulation is disabled or no request exists in this caller's context."),
                @ApiResponse(responseCode = "409", description = "The simulated request is no longer live and unanswered.")
            })
    public ResponseEntity<MembershipProofResult> simulate(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID requestId, @Valid @RequestBody Simulation body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(proofs.simulate(user, societyId,
                requestId.toString(), body.membershipId(), body.outcome()));
    }

    public record Simulation(@NotNull UUID membershipId, @NotNull MembershipProofService.Outcome outcome) { }
}
