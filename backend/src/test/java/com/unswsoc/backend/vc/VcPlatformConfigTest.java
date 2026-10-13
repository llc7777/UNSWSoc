package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class VcPlatformConfigTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(VcPlatformConfig.class);

	@Test
	void testModeIsTheDefault() {
		runner.run(context -> assertThat(context.getBean(VcPlatformClient.class))
				.isInstanceOf(SimulatedVcPlatformClient.class));
	}

	@Test
	void credWorksModeUsesTheRealClient() {
		runner.withPropertyValues(
						"unswsoc.vc.mode=credworks",
						"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
						"unswsoc.vc.credworks.management-token=test-token")
				.run(context -> assertThat(context.getBean(VcPlatformClient.class))
						.isInstanceOf(CredWorksVcPlatformClient.class));
	}

	@Test
	void credWorksModeRefusesToStartWithoutConnectionSettings() {
		runner.withPropertyValues("unswsoc.vc.mode=credworks")
				.run(context -> assertThat(context).hasFailed());
	}
}
