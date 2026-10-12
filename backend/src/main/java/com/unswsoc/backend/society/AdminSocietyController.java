package com.unswsoc.backend.society;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/societies")
public class AdminSocietyController {

	private final SocietyService societies;

	public AdminSocietyController(SocietyService societies) {
		this.societies = societies;
	}

	@GetMapping("/pending")
	public List<SocietyResponse> pending() {
		return societies.pending().stream().map(SocietyResponse::from).toList();
	}

	@PostMapping("/{societyId}/approve")
	public SocietyResponse approve(
			@AuthenticationPrincipal(expression = "userId()") Long adminId, @PathVariable Long societyId) {
		return SocietyResponse.from(societies.approve(adminId, societyId));
	}

	@PostMapping("/{societyId}/reject")
	public SocietyResponse reject(
			@AuthenticationPrincipal(expression = "userId()") Long adminId,
			@PathVariable Long societyId,
			@Valid @RequestBody RejectSocietyBody body) {
		return SocietyResponse.from(societies.reject(adminId, societyId, body.reason()));
	}

	@ExceptionHandler(OptimisticLockingFailureException.class)
	@ResponseStatus(HttpStatus.CONFLICT)
	void decidedConcurrently() {}
}
