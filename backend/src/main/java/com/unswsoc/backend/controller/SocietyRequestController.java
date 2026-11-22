package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateSocietyRequest;
import com.unswsoc.backend.dto.SocietyResponse;
import com.unswsoc.backend.service.SocietyService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Society requests", description = "Signed-in students request new societies and inspect their own requests.")
@RestController
@RequestMapping("/societies/requests")
public class SocietyRequestController {

	private final SocietyService societies;

	public SocietyRequestController(SocietyService societies) {
		this.societies = societies;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Request a new society",
			description = "Creates a pending request for the signed-in student. Name and generated slug must be unique.",
			responses = {
				@ApiResponse(responseCode = "201", description = "Pending society request created.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "409", description = "The requested name or generated society slug is already in use.")
			})
	public SocietyResponse request(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@Valid @RequestBody CreateSocietyRequest body) {
		return SocietyResponse.from(societies.request(userId, body));
	}

	@GetMapping("/mine")
	@Operation(summary = "List my society requests",
			description = "Returns only requests made by the signed-in student.")
	public List<SocietyResponse> mine(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return societies.requestsBy(userId).stream().map(SocietyResponse::from).toList();
	}
}
