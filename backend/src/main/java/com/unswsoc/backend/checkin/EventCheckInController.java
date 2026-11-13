package com.unswsoc.backend.checkin;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;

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

@Tag(name = "Event check-in", description = "Society executives verify a student's membership and record attendance.")
@RestController
@RequestMapping("/societies/{societyId}/events")
public class EventCheckInController {
    private final EventCheckInService service;

    public EventCheckInController(EventCheckInService service) {
        this.service = service;
    }

    // Its own path: GET /societies/{societyId}/events is the society's public event list (H18CBANANA-21)
    @GetMapping("/check-in")
    @Operation(summary = "List my society's events for check-in",
            description = "Only current executives of this approved society. Includes each event's time window and whether check-in is "
                    + "currently open.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Requested data returned.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "403", description = "Only current member executives of this approved society may manage check-in.")
            })
    public ResponseEntity<List<EventCheckInEvent>> events(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId) {
        return privateResponse(service.events(user, societyId));
    }

    @GetMapping("/{eventId}/attendance")
    @Operation(summary = "List an event's recorded attendance",
            description = "Only current executives of this approved society. Returns display names and check-in times; responses must not be "
                    + "cached.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The event does not exist in this society."),
                @ApiResponse(responseCode = "403", description = "Only current member executives of this approved society may read attendance.")
            })
    public ResponseEntity<List<EventAttendance>> attendance(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID eventId) {
        return privateResponse(service.attendance(user, societyId, eventId));
    }

    @PostMapping("/{eventId}/check-ins")
    @Operation(summary = "Start or resume an event check-in proof",
            description = "Only current executives of this approved society while the event is running. Returns a private, short-lived wallet "
                    + "handoff.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The event does not exist in this society."),
                @ApiResponse(responseCode = "409", description = "The event is not currently open for check-in."),
                @ApiResponse(responseCode = "429", description = "Allocation cooldown or provider session capacity reached.",
                        headers = @Header(name = "Retry-After", description = "Seconds to wait when supplied by admission control.",
                                schema = @Schema(type = "integer", minimum = "1"))),
                @ApiResponse(responseCode = "503", description = "Verification is unconfigured, unavailable, or its allocation is busy.",
                        headers = @Header(name = "Retry-After", description = "Present for shared provider backoff; seconds to wait.",
                                schema = @Schema(type = "integer", minimum = "1")))
            })
    public ResponseEntity<MembershipProofRequest> start(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID eventId) {
        return privateResponse(service.start(user, societyId, eventId));
    }

    @PostMapping("/{eventId}/check-ins/{requestId}/result")
    @Operation(summary = "Poll my event check-in proof",
            description = "Only the requesting executive in this society and event. HTTP 200 carries a domain status, including PENDING, "
                    + "ADMITTED, ALREADY_CHECKED_IN, REFUSED, EXPIRED or UNAVAILABLE. A successful proof records attendance once. "
                    + "UNAVAILABLE retries the same request; EXPIRED with PROVIDER_SESSION_LOST requires an explicit new check "
                    + "after a provider restart and records no attendance.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "The event or caller-bound check-in request does not exist.")
            })
    public ResponseEntity<EventCheckInResult> result(@AuthenticationPrincipal(expression = "userId()") UUID user,
            @PathVariable UUID societyId, @PathVariable UUID eventId, @PathVariable UUID requestId) {
        return privateResponse(service.result(user, societyId, eventId, requestId.toString()));
    }

    @PostMapping("/{eventId}/check-ins/{requestId}/simulate")
    @Operation(summary = "Simulate an event attendee's membership answer",
            description = "Only the requesting executive; simulation mode only. Uses a mock membership reference and returns the ordinary "
                    + "check-in result.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
                @ApiResponse(responseCode = "404", description = "Simulation is disabled, or the event or caller-bound check-in request does not exist."),
                @ApiResponse(responseCode = "409", description = "The simulated request is no longer live and unanswered.")
            })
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
