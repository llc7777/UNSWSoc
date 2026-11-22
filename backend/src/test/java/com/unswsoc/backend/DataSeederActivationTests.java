package com.unswsoc.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;

import com.unswsoc.backend.config.ActivityDataSeeder;
import com.unswsoc.backend.config.DataSeeder;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.service.MembershipHistory;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class DataSeederActivationTests {

	private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
			.withUserConfiguration(DataSeeder.class)
			.withBean(java.time.Clock.class, java.time.Clock::systemUTC)
			.withBean(ActivityDataSeeder.class, () -> mock(ActivityDataSeeder.class))
			.withBean(UserRepository.class, () -> mock(UserRepository.class))
			.withBean(SocietyRepository.class, () -> mock(SocietyRepository.class))
			.withBean(MembershipRepository.class, () -> mock(MembershipRepository.class))
			.withBean(RoleRepository.class, () -> mock(RoleRepository.class))
			.withBean(RoleAssignmentRepository.class, () -> mock(RoleAssignmentRepository.class))
			.withBean(MembershipApplicationRepository.class, () -> mock(MembershipApplicationRepository.class))
			.withBean(CredentialVerificationResultRepository.class,
					() -> mock(CredentialVerificationResultRepository.class))
			.withBean(MembershipHistory.class, () -> mock(MembershipHistory.class));

	@Test
	void seedRequiresExplicitEnablementInDevProfile() {
		assertActivation(false, null, "dev");
		assertActivation(false, "false", "dev");
		assertActivation(true, "true", "dev");
	}

	@Test
	void enablementWithoutDevProfileDoesNotActivateSeed() {
		assertActivation(false, "true");
		assertActivation(false, "true", "test");
	}

	@Test
	void productionProfilesBlockSeedEvenWhenDevAndFlagAreEnabled() {
		assertActivation(false, "true", "prod");
		assertActivation(false, "true", "production");
		assertActivation(false, "true", "dev", "prod");
		assertActivation(false, "true", "dev", "production");
	}

	private void assertActivation(boolean expected, String flag, String... profiles) {
		ApplicationContextRunner runner = contextRunner.withInitializer(
				context -> context.getEnvironment().setActiveProfiles(profiles));
		if (flag != null) {
			runner = runner.withPropertyValues("app.seed.enabled=" + flag);
		}
		runner.run(context -> {
			assertNull(context.getStartupFailure());
			assertEquals(expected ? 1 : 0, context.getBeanNamesForType(DataSeeder.class).length);
		});
	}
}
