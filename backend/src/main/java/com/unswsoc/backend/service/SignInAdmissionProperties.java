package com.unswsoc.backend.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("unswsoc.auth.sign-in")
public record SignInAdmissionProperties(
		@DefaultValue("32") int maxOutstanding,
		@DefaultValue("12") int startsPerMinute,
		@DefaultValue("5s") Duration browserCooldown,
		@DefaultValue("10m") Duration retention) {

	public SignInAdmissionProperties {
		if (maxOutstanding < 1 || startsPerMinute < 1 || browserCooldown == null
				|| browserCooldown.isNegative() || browserCooldown.isZero() || retention == null
				|| retention.isNegative() || retention.isZero()) {
			throw new IllegalArgumentException("Sign-in admission limits must be positive");
		}
	}
}
