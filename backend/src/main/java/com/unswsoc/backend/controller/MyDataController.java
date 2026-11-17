package com.unswsoc.backend.controller;

import java.util.UUID;

import com.unswsoc.backend.dto.MyDataResponse;
import com.unswsoc.backend.service.MyDataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "My profile", description = "Minimal profile fields controlled by the signed-in student.")
@RestController
public class MyDataController {

	private final MyDataService data;

	public MyDataController(MyDataService data) {
		this.data = data;
	}

	@GetMapping("/me/data")
	@Operation(summary = "See what the portal stores about me",
			description = "Returns only the signed-in account's stored details, roles and a count of each kind of record "
					+ "linked to it. Raw credentials, presentations and ballot choices are never stored, so never returned.")
	public MyDataResponse myData(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return data.forUser(userId);
	}
}
