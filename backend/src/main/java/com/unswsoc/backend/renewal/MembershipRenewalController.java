package com.unswsoc.backend.renewal;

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

@RestController
public class MembershipRenewalController {
    private final MembershipRenewalService service;

    public MembershipRenewalController(MembershipRenewalService service) {
        this.service = service;
    }

    @GetMapping("/societies/{societyId}/renewal-eligibility")
    public ResponseEntity<RenewalEligibility> eligibility(@AuthenticationPrincipal(expression = "userId()") UUID owner,
            @PathVariable UUID societyId) {
        return privateResponse(service.eligibility(owner, societyId));
    }

    @PostMapping("/societies/{societyId}/renewals")
    public ResponseEntity<RenewalResponse> request(@AuthenticationPrincipal(expression = "userId()") UUID owner,
            @PathVariable UUID societyId) {
        return privateResponse(service.request(owner, societyId));
    }

    @GetMapping("/me/renewals")
    public ResponseEntity<List<RenewalResponse>> mine(@AuthenticationPrincipal(expression = "userId()") UUID owner) {
        return privateResponse(service.mine(owner));
    }

    @GetMapping("/societies/{societyId}/renewals")
    public ResponseEntity<List<RenewalResponse>> pending(@AuthenticationPrincipal(expression = "userId()") UUID executive,
            @PathVariable UUID societyId) {
        return privateResponse(service.pending(executive, societyId));
    }

    @GetMapping("/societies/{societyId}/renewal-policy")
    public ResponseEntity<RenewalPolicy> policy(@AuthenticationPrincipal(expression = "userId()") UUID executive,
            @PathVariable UUID societyId) {
        return privateResponse(service.policy(executive, societyId));
    }

    @PutMapping("/societies/{societyId}/renewal-policy")
    public ResponseEntity<RenewalPolicy> policy(@AuthenticationPrincipal(expression = "userId()") UUID executive,
            @PathVariable UUID societyId, @Valid @RequestBody RenewalPolicy body) {
        return privateResponse(service.policy(executive, societyId, body));
    }

    @PostMapping("/societies/{societyId}/renewals/{renewalId}/approve")
    public ResponseEntity<RenewalResponse> approve(@AuthenticationPrincipal(expression = "userId()") UUID executive,
            @PathVariable UUID societyId, @PathVariable UUID renewalId) {
        return privateResponse(service.approve(executive, societyId, renewalId));
    }

    @PostMapping("/societies/{societyId}/renewals/{renewalId}/reject")
    public ResponseEntity<RenewalResponse> reject(@AuthenticationPrincipal(expression = "userId()") UUID executive,
            @PathVariable UUID societyId, @PathVariable UUID renewalId, @Valid @RequestBody Rejection body) {
        return privateResponse(service.reject(executive, societyId, renewalId, body.reason()));
    }

    @PostMapping("/societies/{societyId}/renewals/{renewalId}/offer")
    public ResponseEntity<RenewalResponse> offer(@AuthenticationPrincipal(expression = "userId()") UUID owner,
            @PathVariable UUID societyId, @PathVariable UUID renewalId) {
        return privateResponse(service.offer(owner, societyId, renewalId));
    }

    @PostMapping("/societies/{societyId}/renewals/{renewalId}/result")
    public ResponseEntity<RenewalResponse> result(@AuthenticationPrincipal(expression = "userId()") UUID owner,
            @PathVariable UUID societyId, @PathVariable UUID renewalId) {
        return privateResponse(service.result(owner, societyId, renewalId));
    }

    @PostMapping("/societies/{societyId}/renewals/{renewalId}/simulate")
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
