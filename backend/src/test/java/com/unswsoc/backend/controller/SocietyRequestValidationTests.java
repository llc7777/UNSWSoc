package com.unswsoc.backend.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.dto.PageResponse;
import com.unswsoc.backend.service.SocietyDirectoryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(SocietyController.class)
class SocietyRequestValidationTests {

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private SocietyDirectoryService directory;

	@ParameterizedTest
	@MethodSource("invalidPagination")
	void invalidPaginationIsRejectedBeforeTheDirectoryIsQueried(String parameter, String value) throws Exception {
		mvc.perform(signedIn(get("/societies").param(parameter, value)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.code").value("BAD_REQUEST"));

		verifyNoInteractions(directory);
	}

	@Test
	void omittedPaginationUsesTheDocumentedDefaults() throws Exception {
		when(directory.browse(null, null, 0, 12)).thenReturn(new PageResponse<>(List.of(), 0, 12, 0, 0));

		mvc.perform(signedIn(get("/societies")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(12));

		verify(directory).browse(null, null, 0, 12);
	}

	@Test
	void emptyPaginationUsesTheSameDefaults() throws Exception {
		when(directory.browse(null, null, 0, 12)).thenReturn(new PageResponse<>(List.of(), 0, 12, 0, 0));

		mvc.perform(signedIn(get("/societies").param("page", "").param("size", "")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(12));

		verify(directory).browse(null, null, 0, 12);
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 50})
	void validPageSizeBoundariesReachTheDirectory(int size) throws Exception {
		when(directory.browse(null, null, 0, size)).thenReturn(new PageResponse<>(List.of(), 0, size, 0, 0));

		mvc.perform(signedIn(get("/societies").param("size", Integer.toString(size))))
				.andExpect(status().isOk()).andExpect(jsonPath("$.size").value(size));

		verify(directory).browse(null, null, 0, size);
	}

	@Test
	void invalidCategoryIsABadRequest() throws Exception {
		mvc.perform(signedIn(get("/societies").param("category", "NOT_A_CATEGORY")))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));

		verifyNoInteractions(directory);
	}

	@Test
	void malformedSocietyIdIsABadRequest() throws Exception {
		mvc.perform(signedIn(get("/societies/not-a-uuid")))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));

		verifyNoInteractions(directory);
	}

	private static MockHttpServletRequestBuilder signedIn(MockHttpServletRequestBuilder request) {
		return request.with(authentication(new TestingAuthenticationToken(
				new SessionUser(UUID.fromString("00000000-0000-0000-0000-000000000200")), null, "ROLE_STUDENT")));
	}

	private static Stream<Arguments> invalidPagination() {
		return Stream.of(
				Arguments.of("page", "-1"),
				Arguments.of("page", "2147483648"),
				Arguments.of("page", "not-a-number"),
				Arguments.of("page", "1.5"),
				Arguments.of("page", " "),
				Arguments.of("size", "0"),
				Arguments.of("size", "-1"),
				Arguments.of("size", "51"),
				Arguments.of("size", "2147483648"),
				Arguments.of("size", "not-a-number"),
				Arguments.of("size", "1.5"),
				Arguments.of("size", " "));
	}
}
