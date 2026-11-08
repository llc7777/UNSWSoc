package com.unswsoc.backend.controller;

import java.util.UUID;

import com.unswsoc.backend.dto.PageResponse;
import com.unswsoc.backend.dto.SocietyDetailResponse;
import com.unswsoc.backend.dto.SocietySummaryResponse;
import com.unswsoc.backend.entity.SocietyCategory;
import com.unswsoc.backend.service.SocietyDirectoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/societies")
@Tag(name = "Society directory", description = "Browse approved societies as a signed-in user")
public class SocietyController {

	private final SocietyDirectoryService directory;

	public SocietyController(SocietyDirectoryService directory) {
		this.directory = directory;
	}

	@GetMapping
	@Operation(summary = "Browse approved societies with optional search and category filter")
	public PageResponse<SocietySummaryResponse> browse(
			@RequestParam(required = false) String search,
			@RequestParam(required = false) SocietyCategory category,
			@Parameter(description = "Zero-based page number; omitted or empty values default to 0")
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@Parameter(description = "Page size from 1 to 50; omitted or empty values default to 12")
			@RequestParam(defaultValue = "12") @Min(1) @Max(50) int size) {
		return directory.browse(search, category, page, size);
	}

	@GetMapping("/{societyId}")
	@Operation(summary = "Show an approved society with its executives", responses = {
		@ApiResponse(responseCode = "200", description = "Approved society profile and executives", useReturnTypeSchema = true),
		@ApiResponse(responseCode = "404", description = "The society is missing or is not approved")
	})
	public SocietyDetailResponse get(@PathVariable UUID societyId) {
		return directory.get(societyId);
	}
}
