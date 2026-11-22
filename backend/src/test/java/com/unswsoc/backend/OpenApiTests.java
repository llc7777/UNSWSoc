package com.unswsoc.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.unswsoc.backend.config.RequestIdFilter;
import com.unswsoc.backend.controller.ApiErrorController;
import com.unswsoc.backend.service.AttendanceSpreadsheet;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@Import(OpenApiTests.DocumentationProbe.class)
class OpenApiTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper mapper;

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping mappings;

	@Value("${server.servlet.session.cookie.name:JSESSIONID}")
	private String sessionCookieName;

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

	@Test
	void documentsEveryProductionControllerOperationAndItsRequestContract() throws Exception {
		JsonNode document = document();
		List<String> documented = new ArrayList<>();
		mappings.getHandlerMethods().forEach((mapping, handler) -> {
			if (!productionController(handler)) {
				return;
			}
			for (String path : mapping.getPatternValues()) {
				mapping.getMethodsCondition().getMethods().forEach(method -> {
					String verb = method.name().toLowerCase(Locale.ROOT);
					String context = method + " " + path;
					JsonNode operation = operation(document, path, verb);
					assertThat(operation.isMissingNode()).as(context).isFalse();
					assertThat(operation.path("summary").asText()).as(context + " summary").isNotBlank();
					assertThat(operation.path("tags").size()).as(context + " tags").isPositive();
					ResponseStatus response = AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), ResponseStatus.class);
					String success = response == null ? "200" : Integer.toString(response.code().value());
					assertThat(operation.path("responses").has(success)).as(context + " success status " + success).isTrue();
					for (MethodParameter parameter : handler.getMethodParameters()) {
						assertRequestParameter(operation, parameter, context);
					}
					documented.add(context);
				});
			}
		});
		assertThat(documented).isNotEmpty();
		assertThat(document.path("paths").has("/error")).isFalse();
		assertThat(operation(document, "/auth/logout", "post").path("summary").asText()).isNotBlank();
	}

	@Test
	void documentsBothSignInResultsAndTheRetryContract() throws Exception {
		JsonNode document = document();
		JsonNode responses = operation(document, "/auth/signin/result", "post").path("responses");
		assertThat(responses.path("200").at("/content/application~1json/schema/$ref").asText())
				.isEqualTo("#/components/schemas/SignInResultResponse");
		JsonNode pending = resolve(document, responses.path("202").at("/content/application~1json/schema"));
		assertThat(pending.path("properties").has("status")).isTrue();
		assertThat(responses.has("401")).isTrue();
		assertThat(responses.path("503").at("/headers/Retry-After/schema").isMissingNode()).isFalse();
		JsonNode start = operation(document, "/auth/signin/start", "post").path("responses");
		for (String code : List.of("429", "503")) {
			assertThat(start.path(code).at("/headers/Retry-After/schema").isMissingNode()).as(code).isFalse();
		}
	}

	@Test
	void documentsMembershipCapacityBackoffAndProviderRestartRecovery() throws Exception {
		JsonNode document = document();
		for (String path : List.of("/societies/{societyId}/membership-proofs",
				"/societies/{societyId}/votes/{voteId}/proofs", "/societies/{societyId}/events/{eventId}/check-ins")) {
			JsonNode start = operation(document, path, "post").path("responses");
			for (String code : List.of("429", "503")) {
				assertThat(start.path(code).at("/headers/Retry-After/schema/type").asText()).as(path + code).isEqualTo("integer");
			}
			assertThat(operation(document, path + "/{requestId}/result", "post").path("description").asText())
					.as(path).contains("PROVIDER_SESSION_LOST");
		}
	}

	@Test
	void documentsCookieAuthenticationAndCsrfAsJointRequirements() throws Exception {
		JsonNode document = document();
		JsonNode schemes = document.at("/components/securitySchemes");
		assertThat(schemes.path("sessionCookie").path("in").asText()).isEqualTo("cookie");
		assertThat(schemes.path("sessionCookie").path("name").asText()).isEqualTo(sessionCookieName);
		assertThat(schemes.path("csrfToken").path("in").asText()).isEqualTo("header");
		assertThat(schemes.path("csrfToken").path("name").asText()).isEqualTo("X-XSRF-TOKEN");
		JsonNode edit = operation(document, "/executive/societies/{societyId}/profile", "put").path("security");
		assertThat(edit.size()).isEqualTo(1);
		assertThat(edit.get(0).has("sessionCookie")).isTrue();
		assertThat(edit.get(0).has("csrfToken")).isTrue();
		JsonNode browse = operation(document, "/societies", "get").path("security");
		assertThat(browse.size()).isEqualTo(1);
		assertThat(browse.get(0).has("sessionCookie")).isTrue();
		assertThat(browse.get(0).has("csrfToken")).isFalse();
		for (String path : List.of("/auth/signin/start", "/auth/signin/result", "/auth/logout")) {
			JsonNode security = operation(document, path, "post").path("security");
			assertThat(security.size()).as(path).isEqualTo(1);
			assertThat(security.get(0).has("csrfToken")).as(path).isTrue();
			assertThat(security.get(0).has("sessionCookie")).as(path).isFalse();
		}
		for (String path : List.of("/auth/csrf", "/internal/ready")) {
			assertThat(operation(document, path, "get").path("security").size()).as(path).isZero();
		}
		JsonNode wallet = operation(document, "/simulated-wallet/{requestId}", "post");
		assertThat(wallet.path("security").size()).isZero();
		assertThat(wallet.path("responses").has("401")).isFalse();
		assertThat(wallet.path("responses").has("403")).isFalse();
	}

	@Test
	void documentsNoContentAndBinaryResponsesWithoutInventingJsonBodies() throws Exception {
		JsonNode document = document();
		for (String path : List.of("/auth/csrf", "/auth/logout")) {
			String verb = path.endsWith("csrf") ? "get" : "post";
			assertThat(operation(document, path, verb).at("/responses/204/content").size()).as(path).isZero();
		}
		JsonNode workbook = operation(document, "/societies/{societyId}/events/{eventId}/attendance/export.xlsx", "get")
				.at("/responses/200");
		assertThat(workbook.path("content").has(AttendanceSpreadsheet.CONTENT_TYPE)).isTrue();
		assertThat(workbook.path("content").path(AttendanceSpreadsheet.CONTENT_TYPE).at("/schema/format").asText())
				.isEqualTo("binary");
		assertThat(workbook.path("headers").has("Content-Disposition")).isTrue();
		JsonNode unavailable = operation(document, "/internal/ready", "get").at("/responses/503/content/application~1json/schema");
		assertThat(unavailable.path("$ref").asText()).isNotEqualTo("#/components/schemas/ApiError");
		assertThat(unavailable.path("example").toString()).contains("starting");
	}

	@Test
	void documentsSafeErrorBodiesAndDomainSpecificRefusals() throws Exception {
		JsonNode document = document();
		JsonNode edit = operation(document, "/executive/societies/{societyId}/profile", "put").path("responses");
		for (String code : List.of("400", "401", "403", "404", "415")) {
			assertThat(edit.path(code).at("/content/application~1json/schema/$ref").asText()).as(code)
					.isEqualTo("#/components/schemas/ApiError");
			assertThat(edit.path(code).path("headers").has(RequestIdFilter.HEADER)).as(code).isTrue();
		}
		assertThat(operation(document, "/societies/{societyId}/votes/{voteId}/ballots", "post").path("responses").has("428"))
				.isTrue();
		assertThat(operation(document, "/societies/{societyId}/members/{membershipId}/revoke", "post")
				.path("responses").has("422")).isTrue();
		assertThat(operation(document, "/societies", "get").path("responses").has("409")).isFalse();
		assertThat(operation(document, "/societies", "get").path("responses").has("403")).isFalse();
		assertThat(operation(document, "/societies/{societyId}/members", "get").path("responses").has("403"))
				.isTrue();
		assertThat(edit.path("403").path("description").asText()).contains("CSRF_INVALID");
		assertThat(document.at("/components/schemas/ApiError/properties/requestId/format").asText()).isEqualTo("uuid");
	}

	@Test
	void generatedSchemasKeepValidationLimitsAndHideInternalValidationMethods() throws Exception {
		JsonNode document = document();
		JsonNode profile = document.at("/components/schemas/UpdateSocietyProfileRequest");
		assertThat(profile.at("/properties/description/maxLength").asInt()).isEqualTo(2000);
		assertThat(profile.at("/properties/links/maxItems").asInt()).isEqualTo(5);
		assertThat(strings(profile.path("required"))).contains("description", "links");
		JsonNode event = document.at("/components/schemas/EventRequest/properties");
		assertThat(event.at("/capacity/minimum").asInt()).isEqualTo(1);
		assertThat(event.at("/capacity/maximum").asInt()).isEqualTo(10_000);
		assertThat(event.has("validTimeWindow")).isFalse();
		JsonNode parameters = operation(document, "/societies/{societyId}", "get").path("parameters");
		JsonNode societyId = parameter(parameters, "societyId", "path");
		assertThat(societyId.path("required").asBoolean()).isTrue();
		assertThat(societyId.at("/schema/format").asText()).isEqualTo("uuid");
	}

	private JsonNode document() throws Exception {
		return mapper.readTree(mockMvc.perform(get("/v3/api-docs").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
	}

	private static boolean productionController(HandlerMethod handler) {
		Class<?> type = handler.getBeanType();
		return type.getName().startsWith("com.unswsoc.backend.") && !type.getName().contains("$")
				&& type != ApiErrorController.class && !AnnotatedElementUtils.hasAnnotation(type, TestComponent.class)
				&& AnnotatedElementUtils.hasAnnotation(type, RestController.class);
	}

	private static void assertRequestParameter(JsonNode operation, MethodParameter argument, String context) {
		if (argument.hasParameterAnnotation(AuthenticationPrincipal.class)
				|| Authentication.class.isAssignableFrom(argument.getParameterType())
				|| ServletRequest.class.isAssignableFrom(argument.getParameterType())
				|| ServletResponse.class.isAssignableFrom(argument.getParameterType())) {
			JsonNode parameters = operation.path("parameters");
			for (int i = 0; i < parameters.size(); i++) {
				assertThat(parameters.get(i).path("name").asText()).as(context + " internal argument")
						.isNotEqualTo(argument.getParameter().getName());
			}
		}
		if (argument.hasParameterAnnotation(RequestBody.class)) {
			assertThat(operation.at("/requestBody/content/application~1json/schema").size())
					.as(context + " request body schema").isPositive();
		}
		PathVariable path = argument.getParameterAnnotation(PathVariable.class);
		RequestParam query = argument.getParameterAnnotation(RequestParam.class);
		if (path != null || query != null) {
			String explicit = path != null ? path.value() : query.value();
			String name = explicit.isEmpty() ? argument.getParameter().getName() : explicit;
			JsonNode documented = parameter(operation.path("parameters"), name, path != null ? "path" : "query");
			assertThat(documented.path("schema").size()).as(context + " parameter " + name).isPositive();
		}
	}

	private static JsonNode parameter(JsonNode parameters, String name, String location) {
		for (int i = 0; i < parameters.size(); i++) {
			JsonNode parameter = parameters.get(i);
			if (name.equals(parameter.path("name").asText()) && location.equals(parameter.path("in").asText())) {
				return parameter;
			}
		}
		throw new AssertionError("Missing " + location + " parameter " + name);
	}

	private static JsonNode operation(JsonNode document, String path, String verb) {
		return document.path("paths").path(path).path(verb);
	}

	private static JsonNode resolve(JsonNode document, JsonNode schema) {
		String reference = schema.path("$ref").asText();
		return reference.startsWith("#/components/schemas/") ? document.at(reference.substring(1)) : schema;
	}

	private static List<String> strings(JsonNode array) {
		List<String> values = new ArrayList<>();
		for (int i = 0; i < array.size(); i++) {
			values.add(array.get(i).asText());
		}
		return values;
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
