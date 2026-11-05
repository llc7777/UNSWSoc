package com.unswsoc.backend.renewal;

import com.unswsoc.backend.entity.Society;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record RenewalPolicy(@NotNull Boolean enabled, @NotNull @Min(1) @Max(365) Integer windowDays,
        @NotNull Boolean approvalRequired) {
    public static RenewalPolicy from(Society society) {
        return new RenewalPolicy(society.isRenewalEnabled(), society.getRenewalWindowDays(), society.isRenewalApprovalRequired());
    }
}
