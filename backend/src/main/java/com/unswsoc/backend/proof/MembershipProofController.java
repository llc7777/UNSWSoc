package com.unswsoc.backend.proof;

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

@RestController
@RequestMapping("/societies/{societyId}/membership-proofs")
public class MembershipProofController {
    private final MembershipProofService proofs;

    public MembershipProofController(MembershipProofService proofs) {
        this.proofs = proofs;
    }

    @PostMapping
    public ResponseEntity<MembershipProofRequest> start(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(proofs.start(user, societyId));
    }

    @PostMapping("/{requestId}/result")
    public ResponseEntity<MembershipProofResult> result(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID requestId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(proofs.result(user, societyId, requestId.toString()));
    }

    @PostMapping("/{requestId}/simulate")
    public ResponseEntity<MembershipProofResult> simulate(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID requestId, @Valid @RequestBody Simulation body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(proofs.simulate(user, societyId,
                requestId.toString(), body.membershipId(), body.outcome()));
    }

    public record Simulation(@NotNull UUID membershipId, @NotNull MembershipProofService.Outcome outcome) { }
}
