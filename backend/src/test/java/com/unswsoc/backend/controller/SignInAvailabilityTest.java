package com.unswsoc.backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.unswsoc.backend.exception.GlobalExceptionHandler;
import com.unswsoc.backend.exception.SignInUnavailableException;
import com.unswsoc.backend.service.AuthService;
import com.unswsoc.backend.service.UserService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SignInAvailabilityTest {

	@ParameterizedTest
	@EnumSource(value = HttpStatus.class, names = {"TOO_MANY_REQUESTS", "SERVICE_UNAVAILABLE"})
	void admissionFailuresAreRetryableApiErrors(HttpStatus failure) throws Exception {
		AuthService auth = mock(AuthService.class);
		when(auth.startSignIn(any())).thenThrow(new SignInUnavailableException(failure, 15));
		var mvc = MockMvcBuilders.standaloneSetup(new AuthController(auth, mock(UserService.class)))
				.setControllerAdvice(new GlobalExceptionHandler()).build();
		mvc.perform(post("/auth/signin/start"))
				.andExpect(status().is(failure.value()))
				.andExpect(header().string("Retry-After", "15"))
				.andExpect(jsonPath("$.code").value("SIGN_IN_UNAVAILABLE"))
				.andExpect(jsonPath("$.status").value(failure.value()));
	}
}
