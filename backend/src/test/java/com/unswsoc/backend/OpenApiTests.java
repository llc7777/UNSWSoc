package com.unswsoc.backend;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@Import(OpenApiTests.DocumentationProbe.class)
class OpenApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void servesDevelopmentApiDocsWithoutAuthentication() throws Exception {
		mockMvc.perform(get("/v3/api-docs").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.openapi", startsWith("3.")))
				.andExpect(jsonPath("$.info.title").value("UNSWSoc"))
				.andExpect(jsonPath("$.paths['/openapi-test/probe'].get.responses['200']").exists());
	}

	@Test
	void servesSwaggerUiAndItsConfigurationWithoutAuthentication() throws Exception {
		mockMvc.perform(get("/swagger-ui.html"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/swagger-ui/index.html"));
		mockMvc.perform(get("/swagger-ui/index.html"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
		mockMvc.perform(get("/v3/api-docs/swagger-config").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.url").value("/v3/api-docs"));
	}

	@Test
	void keepsOtherEndpointsAuthenticated() throws Exception {
		mockMvc.perform(get("/api/societies").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isUnauthorized());
	}

	@TestComponent
	@RestController
	static class DocumentationProbe {

		@GetMapping("/openapi-test/probe")
		public String probe() {
			return "probe";
		}
	}
}
