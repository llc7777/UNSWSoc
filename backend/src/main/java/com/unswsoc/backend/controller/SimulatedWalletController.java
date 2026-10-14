package com.unswsoc.backend.controller;

import java.util.NoSuchElementException;

import com.unswsoc.backend.dto.SimulatedPresentationRequest;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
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
public class SimulatedWalletController {

	private final SimulatedVcPlatformClient wallet;

	public SimulatedWalletController(SimulatedVcPlatformClient wallet) {
		this.wallet = wallet;
	}

	@PostMapping("/{requestId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Test mode only: answer a pending credential request as the student's wallet")
	public void present(@PathVariable String requestId, @Valid @RequestBody SimulatedPresentationRequest body) {
		wallet.present(requestId, body.outcome(), body.studentId());
	}

	@ExceptionHandler(NoSuchElementException.class)
	ProblemDetail unknownRequest(NoSuchElementException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
	}

	@ExceptionHandler(IllegalStateException.class)
	ProblemDetail alreadyAnsweredOrExpired(IllegalStateException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
	}

	@ExceptionHandler(IllegalArgumentException.class)
	ProblemDetail missingStudentId(IllegalArgumentException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
	}
}
