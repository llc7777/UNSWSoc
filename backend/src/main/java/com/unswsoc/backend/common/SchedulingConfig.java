package com.unswsoc.backend.common;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on scheduled jobs. Each job decides for itself whether it runs. */
@Configuration
@EnableScheduling
class SchedulingConfig {
}
