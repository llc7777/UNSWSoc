package com.unswsoc.backend.checkin;

import com.unswsoc.backend.proof.MembershipProofRequest;
import com.unswsoc.backend.proof.MembershipProofService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/societies/{societyId}/events")
public class EventCheckInController {
    private final EventCheckInService service;

    public EventCheckInController(EventCheckInService service) {
        this.service = service;
    }

    // Its own path: GET /societies/{societyId}/events is the society's public event list (H18CBANANA-21)
    @GetMapping("/check-in")
    public ResponseEntity<List<EventCheckInEvent>> events(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId) {
        return privateResponse(service.events(user, societyId));
    }

    @GetMapping("/{eventId}/attendance")
    public ResponseEntity<List<EventAttendance>> attendance(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID eventId) {
        return privateResponse(service.attendance(user, societyId, eventId));
    }

    @PostMapping("/{eventId}/check-ins")
    public ResponseEntity<MembershipProofRequest> start(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID eventId) {
        return privateResponse(service.start(user, societyId, eventId));
    }

    @PostMapping("/{eventId}/check-ins/{requestId}/result")
    public ResponseEntity<EventCheckInResult> result(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID eventId, @PathVariable UUID requestId) {
        return privateResponse(service.result(user, societyId, eventId, requestId.toString()));
    }

    @PostMapping("/{eventId}/check-ins/{requestId}/simulate")
    public ResponseEntity<EventCheckInResult> simulate(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID eventId, @PathVariable UUID requestId,
            @Valid @RequestBody Simulation body) {
        return privateResponse(service.simulate(user, societyId, eventId, requestId.toString(), body.membershipId(), body.outcome()));
    }

    private static <T> ResponseEntity<T> privateResponse(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record Simulation(@NotNull UUID membershipId, @NotNull MembershipProofService.Outcome outcome) { }
}
