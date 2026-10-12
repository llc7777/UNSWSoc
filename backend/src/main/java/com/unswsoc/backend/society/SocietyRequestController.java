package com.unswsoc.backend.society;

import jakarta.validation.Valid;
import java.util.List;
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
	public SocietyResponse request(
			@AuthenticationPrincipal(expression = "userId()") Long userId,
			@Valid @RequestBody SocietyRequestBody body) {
		return SocietyResponse.from(societies.request(userId, body));
	}

	@GetMapping("/mine")
	public List<SocietyResponse> mine(@AuthenticationPrincipal(expression = "userId()") Long userId) {
		return societies.requestsBy(userId).stream().map(SocietyResponse::from).toList();
	}
}
