package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.exception.SignInUnavailableException;
import com.unswsoc.backend.service.SignInAdmission;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;

class VcPlatformConfigTest {

	private static final Instant NOW = Instant.parse("2036-01-01T00:00:00Z");
	private final Clock clock = mock(Clock.class);
	private final VcRequestStore requests = spy(new TestVcRequestStore());
	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withBean(Clock.class, () -> clock)
			.withBean(VcRequestStore.class, () -> requests)
			.withUserConfiguration(VcPlatformConfig.class);
	private final ApplicationContextRunner trusted = runner.withPropertyValues(
			"unswsoc.vc.credworks.trust.institution-id=unsw",
			"unswsoc.vc.credworks.trust.issuer-did=did:web:issuer.test",
			"unswsoc.vc.credworks.trust.verifier-did=did:web:verifier.test",
			"unswsoc.vc.credworks.trust.issuer-key-thumbprint=" + "i".repeat(43),
			"unswsoc.vc.credworks.trust.verifier-key-thumbprint=" + "v".repeat(43));

	@BeforeEach
	void fixBusinessTime() {
		when(clock.instant()).thenReturn(NOW);
	}

	@Test
	void testModeIsTheDefault() {
		runner.run(context -> assertThat(context.getBean(VcPlatformClient.class))
				.isInstanceOf(SimulatedVcPlatformClient.class));
	}

	@Test
	void wiredSimulatedPresentationsExpireAtTheSharedClockDeadline() {
		runner.run(context -> {
			var client = context.getBean(VcPlatformClient.class);
			var request = client.startPresentation(PresentationProfile.STUDENT_SIGN_IN, "Sign in");
			assertThat(request.expiresAt()).isEqualTo(NOW.plusSeconds(120));
			when(clock.instant()).thenReturn(NOW.plusSeconds(119));
			assertThat(client.fetchResult(request.requestId()).status()).isEqualTo(PresentationStatus.PENDING);
			when(clock.instant()).thenReturn(NOW.plusSeconds(120));
			assertThat(client.fetchResult(request.requestId()).status()).isEqualTo(PresentationStatus.TIMED_OUT);
		});
	}

	@Test
	void wiredRealClientChecksRequestExpiryWithTheSharedClockWithoutCallingTheProvider() {
		doReturn(new VcRequestStore.Claim(VcRequestStore.State.EXPIRED, null, null))
				.when(requests).claim(anyString(), any(Instant.class), any(Duration.class));
		trusted.withPropertyValues(
				"unswsoc.vc.mode=credworks",
				"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
				"unswsoc.vc.credworks.management-token=test-token")
				.run(context -> {
					var client = context.getBean(VcPlatformClient.class);
					assertThat(client.fetchResult("expired-request").status()).isEqualTo(PresentationStatus.TIMED_OUT);
					verify(requests).claim("expired-request", NOW, Duration.ofSeconds(30));
				});
	}

	@Test
	void wiredAdmissionRateWindowAdvancesOnlyWithTheSharedClock() {
		trusted.withPropertyValues(
				"unswsoc.vc.mode=credworks",
				"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
				"unswsoc.vc.credworks.management-token=test-token",
				"unswsoc.auth.sign-in.starts-per-minute=1")
				.run(context -> {
					var admission = context.getBean(SignInAdmission.class);
					assertThat(admission.reserve()).isNotNull();
					assertThatThrownBy(admission::reserve).isInstanceOfSatisfying(SignInUnavailableException.class,
							failure -> assertThat(failure.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
					when(clock.instant()).thenReturn(NOW.plusSeconds(60));
					assertThat(admission.reserve()).isNotNull();
				});
	}

	@Test
	void simulatedWalletIsOpenOnlyInTestMode() {
		runner.run(context -> assertThat(context).hasSingleBean(WebSecurityCustomizer.class));
		trusted.withPropertyValues(
						"unswsoc.vc.mode=credworks",
						"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
						"unswsoc.vc.credworks.management-token=test-token")
				.run(context -> assertThat(context).doesNotHaveBean(WebSecurityCustomizer.class));
	}

	@Test
	void credWorksModeUsesTheRealClient() {
		trusted.withPropertyValues(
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

	@Test
	void credWorksModeRefusesToStartWithoutTrustSettings() {
		runner.withPropertyValues("unswsoc.vc.mode=credworks",
				"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
				"unswsoc.vc.credworks.management-token=test-token")
				.run(context -> assertThat(context).hasFailed());
	}

	@Test
	void invalidKeyPinPreventsStartup() {
		trusted.withPropertyValues("unswsoc.vc.mode=credworks",
				"unswsoc.vc.credworks.management-url=http://127.0.0.1:3081",
				"unswsoc.vc.credworks.management-token=test-token",
				"unswsoc.vc.credworks.trust.issuer-key-thumbprint=invalid")
				.run(context -> assertThat(context).hasFailed());
	}
}
