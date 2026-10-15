package com.unswsoc.backend.controller;

import java.util.UUID;

import com.unswsoc.backend.dto.PageResponse;
import com.unswsoc.backend.dto.SocietyDetailResponse;
import com.unswsoc.backend.dto.SocietySummaryResponse;
import com.unswsoc.backend.entity.SocietyCategory;
import com.unswsoc.backend.service.SocietyDirectoryService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/societies")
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
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "12") int size) {
		return directory.browse(search, category, page, size);
	}

	@GetMapping("/{societyId}")
	@Operation(summary = "Show an approved society with its executives")
	public SocietyDetailResponse get(@PathVariable UUID societyId) {
		return directory.get(societyId);
	}
}