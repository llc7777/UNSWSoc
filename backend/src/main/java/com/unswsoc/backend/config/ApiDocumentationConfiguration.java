package com.unswsoc.backend.config;

import com.unswsoc.backend.controller.AuthController;
import com.unswsoc.backend.controller.ReadinessController;
import com.unswsoc.backend.controller.SimulatedWalletController;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.Arrays;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.HandlerMethod;

/** Common transport contracts; domain responses remain beside their controller operations. */
@Configuration(proxyBeanMethods = false)
@Profile("dev & !prod & !production")
class ApiDocumentationConfiguration {

	private static final String SESSION = "sessionCookie";
	private static final String CSRF = "csrfToken";
	private static final String ERROR = "#/components/schemas/ApiError";

	@Bean
	OpenApiCustomizer apiTransportContract(
			@Value("${server.servlet.session.cookie.name:JSESSIONID}") String cookieName) {
		return api -> {
			Components components = api.getComponents() == null ? new Components() : api.getComponents();
			components.addSecuritySchemes(SESSION, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
					.in(SecurityScheme.In.COOKIE).name(cookieName)
					.description("Server-side Redis session established by credential sign-in; not a bearer JWT."));
			components.addSecuritySchemes(CSRF, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
					.in(SecurityScheme.In.HEADER).name("X-XSRF-TOKEN")
					.description("GET /auth/csrf sets XSRF-TOKEN. Echo that cookie in this header on unsafe requests; "
							+ "read the refreshed cookie after sign-in. The simulated wallet bypasses this requirement."));
			components.addSchemas("ApiError", new ObjectSchema()
					.addProperty("status", new IntegerSchema().description("HTTP response status").example(400))
					.addProperty("code", new StringSchema().description("Stable machine-readable error code").example("BAD_REQUEST"))
					.addProperty("message", new StringSchema().description("Safe user-facing explanation").example("Bad Request"))
					.addProperty("requestId", new StringSchema().format("uuid").description("Matches X-Request-Id"))
					.required(List.of("status", "code", "message", "requestId")));
			api.setComponents(components);
			// Logout is implemented by Spring Security, so MVC controller discovery cannot find it.
			Operation logout = new Operation().operationId("logout").addTagsItem("Authentication")
					.summary("Sign out and invalidate the server-side session")
					.description("Requires CSRF. Returns 204 even when already signed out; no response body.")
					.security(List.of(new SecurityRequirement().addList(CSRF)))
					.responses(new ApiResponses().addApiResponse("204", new ApiResponse().description("Signed out"))
							.addApiResponse("403", errorResponse("CSRF_INVALID: missing or invalid CSRF token")));
			addRequestIdHeaders(logout);
			api.path("/auth/logout", new PathItem().post(logout));
		};
	}

	@Bean
	OperationCustomizer apiOperationContract() {
		return (operation, handler) -> {
			Class<?> controller = handler.getBeanType();
			boolean wallet = controller == SimulatedWalletController.class;
			boolean readiness = controller == ReadinessController.class;
			boolean auth = controller == AuthController.class;
			boolean anonymous = wallet || readiness || auth && !"me".equals(handler.getMethod().getName());
			boolean unsafe = handler.hasMethodAnnotation(org.springframework.web.bind.annotation.PostMapping.class)
					|| handler.hasMethodAnnotation(org.springframework.web.bind.annotation.PutMapping.class)
					|| handler.hasMethodAnnotation(org.springframework.web.bind.annotation.PatchMapping.class)
					|| handler.hasMethodAnnotation(org.springframework.web.bind.annotation.DeleteMapping.class);
			if (operation.getResponses() == null) {
				operation.setResponses(new ApiResponses());
			}
			SecurityRequirement security = new SecurityRequirement();
			if (!anonymous) {
				security.addList(SESSION);
				operation.getResponses().putIfAbsent("401", errorResponse("UNAUTHENTICATED, SESSION_EXPIRED or ACCOUNT_SUSPENDED"));
			}
			if (!anonymous && hasPermissionCheck(handler)) {
				operation.getResponses().putIfAbsent("403", errorResponse("Insufficient role, society scope or eligibility"));
			}
			if (unsafe && !wallet) {
				security.addList(CSRF);
				ApiResponse forbidden = operation.getResponses().computeIfAbsent("403", code ->
						errorResponse("Insufficient permission or missing/invalid CSRF token (CSRF_INVALID)"));
				if (!forbidden.getDescription().contains("CSRF")) {
					forbidden.setDescription(forbidden.getDescription() + " Also CSRF_INVALID for a missing or invalid CSRF token.");
				}
			}
			operation.setSecurity(security.isEmpty() ? List.of() : List.of(security));
			MethodParameter[] parameters = handler.getMethodParameters();
			if (Arrays.stream(parameters).anyMatch(ApiDocumentationConfiguration::requiresBinding)) {
				operation.getResponses().putIfAbsent("400", errorResponse("Malformed JSON, missing required data or invalid request values"));
			}
			if (Arrays.stream(parameters).anyMatch(parameter -> parameter.hasParameterAnnotation(RequestBody.class))) {
				operation.getResponses().putIfAbsent("415", errorResponse("Request body must use a supported Content-Type, normally application/json"));
			}
			operation.getResponses().forEach((code, response) -> {
				if (!readiness && code.matches("[45][0-9]{2}")) {
					response.setContent(errorContent());
				}
				if (auth && ("429".equals(code) || "503".equals(code))) {
					response.addHeaderObject("Retry-After", new Header().description("Seconds before retrying")
							.schema(new IntegerSchema().minimum(java.math.BigDecimal.ONE)));
				}
			});
			addRequestIdHeaders(operation);
			return operation;
		};
	}

	private static boolean requiresBinding(MethodParameter parameter) {
		return parameter.hasParameterAnnotation(RequestBody.class)
				|| parameter.getParameterType() != String.class && (parameter.hasParameterAnnotation(PathVariable.class)
						|| parameter.hasParameterAnnotation(RequestParam.class));
	}

	private static boolean hasPermissionCheck(HandlerMethod handler) {
		if (handler.hasMethodAnnotation(PreAuthorize.class)
				|| AnnotatedElementUtils.hasAnnotation(handler.getBeanType(), PreAuthorize.class)) {
			return true;
		}
		RequestMapping base = AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(), RequestMapping.class);
		RequestMapping method = AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), RequestMapping.class);
		String[] prefixes = base == null || base.path().length == 0 ? new String[] {""} : base.path();
		String[] paths = method == null || method.path().length == 0 ? new String[] {""} : method.path();
		for (String prefix : prefixes) {
			for (String path : paths) {
				String fullPath = prefix + path;
				if (fullPath.startsWith("/admin/") || fullPath.startsWith("/executive/")) {
					return true;
				}
			}
		}
		return false;
	}

	private static ApiResponse errorResponse(String description) {
		return new ApiResponse().description(description).content(errorContent());
	}

	private static Content errorContent() {
		return new Content().addMediaType(MediaType.APPLICATION_JSON_VALUE,
				new io.swagger.v3.oas.models.media.MediaType().schema(new Schema<>().$ref(ERROR)));
	}

	private static void addRequestIdHeaders(Operation operation) {
		operation.getResponses().values().forEach(response -> response.addHeaderObject(RequestIdFilter.HEADER,
				new Header().description("Server-generated correlation ID; also returned as requestId in ApiError")
						.schema(new StringSchema().format("uuid"))));
	}
}
