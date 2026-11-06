package com.unswsoc.backend.renewal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Membership renewal", description = "Owner-only pre-expiry renewal and society-scoped executive policy and review.")
@RestController
public class MembershipRenewalController {
    private final MembershipRenewalService service;

    public MembershipRenewalController(MembershipRenewalService service) {
        this.service = service;
    }

    @GetMapping("/societies/{societyId}/renewal-eligibility")
    @Operation(summary = "Check my membership renewal eligibility",
            description = "Returns HTTP 200 with eligible and reason fields even when renewal is unavailable or the caller has no membership. "
                    + "The society must be approved.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The approved society does not exist.")
            })
    public ResponseEntity<RenewalEligibility> eligibility(@AuthenticationPrincipal(expression = "userId()") UUID owner,
            @PathVariable UUID societyId) {
        return privateResponse(service.eligibility(owner, societyId));
    }

    @PostMapping("/societies/{societyId}/renewals")
    @Operation(summary = "Request or resume my membership renewal",
            description = "The membership owner requests renewal within the configured window. Reuses an open renewal for the same membership "
                    + "term. Executive approval may be required; requesting does not itself extend membership.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The approved society does not exist."),
                @ApiResponse(responseCode = "409", description = "Renewal is disabled, outside its window, ineligible, or the original real credential is not linked."),
                @ApiResponse(responseCode = "503", description = "The renewal provider is not configured or available.")
            })
    public ResponseEntity<RenewalResponse> request(@AuthenticationPrincipal(expression = "userId()") UUID owner,
            @PathVariable UUID societyId) {
        return privateResponse(service.request(owner, societyId));
    }

    @GetMapping("/me/renewals")
    @Operation(summary = "List my membership renewals",
            description = "Returns only the signed-in member's renewals, newest first. Private wallet handoffs are visible only to their owner.")
    public ResponseEntity<List<RenewalResponse>> mine(@AuthenticationPrincipal(expression = "userId()") UUID owner) {
        return privateResponse(service.mine(owner));
    }

    @GetMapping("/societies/{societyId}/renewals")
    @Operation(summary = "List pending society renewal requests",
            description = "Only current member executives assigned to this approved society. Wallet handoffs are not exposed to reviewers.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The approved society does not exist."),
                @ApiResponse(responseCode = "403", description = "Only current member executives of this approved society may review renewals.")
            })
    public ResponseEntity<List<RenewalResponse>> pending(@AuthenticationPrincipal(expression = "userId()") UUID executive,
            @PathVariable UUID societyId) {
        return privateResponse(service.pending(executive, societyId));
    }

    @GetMapping("/societies/{societyId}/renewal-policy")
    @Operation(summary = "Read a society's renewal policy",
            description = "Only current member executives assigned to this approved society.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The approved society does not exist."),
                @ApiResponse(responseCode = "403", description = "Only current member executives of this approved society may read its renewal policy.")
            })
    public ResponseEntity<RenewalPolicy> policy(@AuthenticationPrincipal(expression = "userId()") UUID executive,
            @PathVariable UUID societyId) {
        return privateResponse(service.policy(executive, societyId));
    }

    @PutMapping("/societies/{societyId}/renewal-policy")
    @Operation(summary = "Replace a society's renewal policy",
            description = "Only current member executives assigned to this approved society. Controls enablement, a 1-365 day pre-expiry window "
                    + "and executive approval.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The approved society does not exist.")
            })
    public ResponseEntity<RenewalPolicy> policy(@AuthenticationPrincipal(expression = "userId()") UUID executive,
            @PathVariable UUID societyId, @Valid @RequestBody RenewalPolicy body) {
        return privateResponse(service.policy(executive, societyId, body));
    }

    @PostMapping("/societies/{societyId}/renewals/{renewalId}/approve")
    @Operation(summary = "Approve a pending membership renewal",
            description = "Only current member executives assigned to this society. Approval records the decision; it does not synchronously "
                    + "issue the replacement credential.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The approved society or the caller's scoped renewal does not exist."),
                @ApiResponse(responseCode = "409", description = "The renewal has already been reviewed.")
            })
    public ResponseEntity<RenewalResponse> approve(@AuthenticationPrincipal(expression = "userId()") UUID executive,
            @PathVariable UUID societyId, @PathVariable UUID renewalId) {
        return privateResponse(service.approve(executive, societyId, renewalId));
    }

    @PostMapping("/societies/{societyId}/renewals/{renewalId}/reject")
    @Operation(summary = "Reject a pending membership renewal",
            description = "Only current member executives assigned to this society; a nonblank rejection reason is required.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The approved society or the caller's scoped renewal does not exist."),
                @ApiResponse(responseCode = "409", description = "The renewal has already been reviewed.")
            })
    public ResponseEntity<RenewalResponse> reject(@AuthenticationPrincipal(expression = "userId()") UUID executive,
            @PathVariable UUID societyId, @PathVariable UUID renewalId, @Valid @RequestBody Rejection body) {
        return privateResponse(service.reject(executive, societyId, renewalId, body.reason()));
    }

    @PostMapping("/societies/{societyId}/renewals/{renewalId}/offer")
    @Operation(summary = "Start or resume my approved renewal offer",
            description = "Only the membership owner. HTTP 200 reports workflow and provider availability in the response body, including "
                    + "uncertain outcomes; do not interpret it alone as issuance success.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The approved society or the caller's scoped renewal does not exist.")
            })
    public ResponseEntity<RenewalResponse> offer(@AuthenticationPrincipal(expression = "userId()") UUID owner,
            @PathVariable UUID societyId, @PathVariable UUID renewalId) {
        return privateResponse(service.offer(owner, societyId, renewalId));
    }

    @PostMapping("/societies/{societyId}/renewals/{renewalId}/result")
    @Operation(summary = "Refresh my membership renewal result",
            description = "Only the membership owner. HTTP 200 reports the renewal's domain state. A confirmed successor activates the new term "
                    + "only after the provider confirms retirement of the predecessor credential.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The approved society or the caller's scoped renewal does not exist.")
            })
    public ResponseEntity<RenewalResponse> result(@AuthenticationPrincipal(expression = "userId()") UUID owner,
            @PathVariable UUID societyId, @PathVariable UUID renewalId) {
        return privateResponse(service.result(owner, societyId, renewalId));
    }

    @PostMapping("/societies/{societyId}/renewals/{renewalId}/simulate")
    @Operation(summary = "Simulate completion of my renewal offer",
            description = "Only the membership owner and simulated renewal provider. A successful simulated completion follows the ordinary "
                    + "renewal result path.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "Simulation is disabled, or the approved society or owned renewal does not exist."),
                @ApiResponse(responseCode = "409", description = "No approved simulated offer is awaiting a wallet response.")
            })
    public ResponseEntity<RenewalResponse> simulate(@AuthenticationPrincipal(expression = "userId()") UUID owner,
            @PathVariable UUID societyId, @PathVariable UUID renewalId, @Valid @RequestBody Simulation body) {
        return privateResponse(service.simulate(owner, societyId, renewalId, body.successful()));
    }

    private static <T> ResponseEntity<T> privateResponse(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record Rejection(@NotBlank @Size(max = 500) String reason) { }

    public record Simulation(@NotNull Boolean successful) { }
}
