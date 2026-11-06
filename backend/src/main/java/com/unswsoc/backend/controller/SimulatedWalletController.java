package com.unswsoc.backend.controller;

import java.util.NoSuchElementException;

import com.unswsoc.backend.dto.ApiError;
import com.unswsoc.backend.dto.SimulatedPresentationRequest;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test mode only (H18CBANANA-3): plays the student's wallet, so a sign-in or eligibility check can
 * be finished with any outcome, valid or not. Every result it produces is labelled simulated.
 */
@RestController
@RequestMapping("/simulated-wallet")
@ConditionalOnProperty(name = "unswsoc.vc.mode", havingValue = "simulated", matchIfMissing = true)
@Tag(name = "Simulated wallet", description = "Simulated credential responses; unavailable in real VC mode")
public class SimulatedWalletController {

	private final SimulatedVcPlatformClient wallet;

	public SimulatedWalletController(SimulatedVcPlatformClient wallet) {
		this.wallet = wallet;
	}

	@PostMapping("/{requestId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Test mode only: answer a pending credential request as the student's wallet")
	@ApiResponses({
		@ApiResponse(responseCode = "204", description = "The simulated wallet answer was accepted", content = @Content),
		@ApiResponse(responseCode = "400", description = "Invalid outcome or missing/invalid student identifier for a valid sign-in"),
		@ApiResponse(responseCode = "404", description = "The credential request does not exist"),
		@ApiResponse(responseCode = "409", description = "The request expired, was answered, or cannot accept an answer")
	})
	public void present(@PathVariable String requestId, @Valid @RequestBody SimulatedPresentationRequest body) {
		wallet.present(requestId, body.outcome(), body.studentId());
	}

	@ExceptionHandler(NoSuchElementException.class)
	ResponseEntity<ApiError> unknownRequest(NoSuchElementException e) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
				.body(ApiError.of(404, "NOT_FOUND", "Credential request not found"));
	}

	@ExceptionHandler(IllegalStateException.class)
	ResponseEntity<ApiError> alreadyAnsweredOrExpired(IllegalStateException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(ApiError.of(409, "CONFLICT", "Credential request has expired or was already answered"));
	}

	@ExceptionHandler(IllegalArgumentException.class)
	ResponseEntity<ApiError> missingStudentId(IllegalArgumentException e) {
		return ResponseEntity.badRequest()
				.body(ApiError.of(400, "BAD_REQUEST", "A valid student identifier is required for a successful sign-in"));
	}
}
