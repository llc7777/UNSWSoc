package com.unswsoc.backend.controller;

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

@RestController
@RequestMapping("/societies/requests")
public class SocietyRequestController {

	private final SocietyService societies;

	public SocietyRequestController(SocietyService societies) {
		this.societies = societies;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Request a new society")
	public SocietyResponse request(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@Valid @RequestBody CreateSocietyRequest body) {
		return SocietyResponse.from(societies.request(userId, body));
	}

	@GetMapping("/mine")
	@Operation(summary = "List the society requests made by the signed-in student")
	public List<SocietyResponse> mine(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return societies.requestsBy(userId).stream().map(SocietyResponse::from).toList();
	}
}
