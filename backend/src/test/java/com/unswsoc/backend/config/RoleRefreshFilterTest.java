package com.unswsoc.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.service.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpSession;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

class RoleRefreshFilterTest {

	private final UserService users = mock(UserService.class);
	private final FilterChain chain = mock(FilterChain.class);
	private final UUID userId = UUID.randomUUID();

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	@Test
	void sessionAlreadyEndedByAConcurrentRequestIsNotAnError() throws Exception {
		when(users.statusOf(userId)).thenReturn(Optional.of(UserStatus.SUSPENDED));
		HttpSession session = mock(HttpSession.class);
		doThrow(new IllegalStateException("already invalidated")).when(session).invalidate();
		var request = new MockHttpServletRequest() {
			@Override
			public HttpSession getSession(boolean create) {
				return session;
			}
		};
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
				new SessionUser(userId), null, AuthorityUtils.NO_AUTHORITIES));

		assertThatCode(() -> new RoleRefreshFilter(users).doFilter(request, new MockHttpServletResponse(), chain))
				.doesNotThrowAnyException();

		verify(session).invalidate();
		assertThat(request.getAttribute(RoleRefreshFilter.SUSPENDED)).isEqualTo(true);
		assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
		verify(chain).doFilter(any(), any());
	}
}
