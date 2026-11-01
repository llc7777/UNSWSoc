package com.unswsoc.backend.common;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on scheduled jobs, such as membership expiry. Set MEMBERSHIP_EXPIRY_ENABLED=false to switch them off. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "unswsoc.membership-expiry.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig {
}
