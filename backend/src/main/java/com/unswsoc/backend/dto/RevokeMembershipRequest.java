package com.unswsoc.backend.dto;

import com.unswsoc.backend.entity.Membership;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Why an executive is revoking a membership; shown to the society's executives, not to the member. The reason
 * is stripped on the way in, so the length limit applies to what is stored, as Membership.revoke checks it.
 */
public record RevokeMembershipRequest(
		@NotBlank @Size(max = Membership.MAX_REASON_LENGTH) String reason) {

	public RevokeMembershipRequest {
		reason = reason == null ? null : reason.strip();
	}
}
