package com.stockempresas.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import java.net.URI;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.Cookie;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

import org.hibernate.exception.LockAcquisitionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.stockempresas.shared.RateLimitProperties.Limit;

@WebMvcTest(controllers = ApiExceptionHandlerTest.FailingController.class)
@Import({ SecurityConfig.class, ClockConfig.class, ApiExceptionHandlerTest.FailingController.class })
@ExtendWith(OutputCaptureExtension.class)
@WithMockUser
class ApiExceptionHandlerTest {

	@Autowired
	MockMvcTester mvc;

	// Nothing here replaces the numbers of the application, and RateLimitTest sets its own.
	@Test
	void loadsTheAgreedRateLimits(@Autowired RateLimitProperties limits) {
		assertThat(limits).isEqualTo(new RateLimitProperties(new Limit(100, Duration.ofMinutes(1)),
				new Limit(10, Duration.ofMinutes(1)), new Limit(5, Duration.ofHours(1)),
				new Limit(10, Duration.ofMinutes(1))));
	}

	@Test
	void reportsEveryWrongFieldWithoutLoggingTheValues(CapturedOutput output) {
		var body = assertProblem(post("{\"name\":\"\",\"price\":-98765}"), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");

		assertThat(body.get("errors")).asInstanceOf(LIST)
			.containsExactlyInAnyOrder(Map.of("field", "name", "message", "Falta el nombre"),
					Map.of("field", "price", "message", "Tiene que ser mayor a cero"));
		assertThat(output).doesNotContain("-98765");
	}

	@Test
	void answersAValueThatCannotBeConvertedWithoutInternalText() {
		var body = assertProblem(get("/test/products/search?page=abc&status=zzz"), HttpStatus.BAD_REQUEST,
				"VALIDATION_ERROR");

		assertThat(body.get("errors")).asInstanceOf(LIST)
			.containsExactlyInAnyOrder(Map.of("field", "page", "message", "El valor no es válido."),
					Map.of("field", "status", "message", "El valor no es válido."));
		assertThat(body.toString()).doesNotContain("java", "com.stockempresas", "zzz");
	}

	@Test
	void answersBrokenJsonWithoutParserText() {
		var body = assertProblem(post("{\"name\":"), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");

		assertThat(body).containsEntry("errors", List.of()).containsEntry("detail", "Hay datos para corregir.");
	}

	@ParameterizedTest
	@CsvSource(delimiter = ';', textBlock = """
			id;              /test/products/zzz
			Idempotency-Key; /test/operations
			""")
	void namesAParameterOrAHeaderThatCannotBeConverted(String field, String uri, CapturedOutput output) {
		var result = mvc.get().uri(uri).header("Idempotency-Key", "zzz").exchange();

		var body = assertProblem(result, HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
		assertThat(body.get("errors")).isEqualTo(List.of(Map.of("field", field, "message", "El valor no es válido.")));
		assertThat(body.toString()).doesNotContain("java", "UUID");
		assertThat(output).doesNotContain("zzz");
	}

	@Test
	void namesAMissingHeader() {
		var body = assertProblem(get("/test/operations"), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");

		assertThat(body.get("errors")).isEqualTo(List.of(Map.of("field", "Idempotency-Key", "message", "Falta este dato.")));
	}

	@ParameterizedTest
	@ValueSource(strings = { "\"zzz\"", "1.5", "99999999999", "{}", "[]" })
	void namesAFieldOfTheJsonThatCannotBeConverted(String price) {
		var body = assertProblem(post("{\"name\":\"A\",\"price\":" + price + "}"), HttpStatus.BAD_REQUEST,
				"VALIDATION_ERROR");

		assertThat(body.get("errors")).isEqualTo(List.of(Map.of("field", "price", "message", "El valor no es válido.")));
		assertThat(body.toString()).doesNotContain("java", "zzz");
	}

	// The name is the one Bean Validation gives: the last case has the right type and a wrong value.
	@ParameterizedTest
	@CsvSource(delimiter = ';', textBlock = """
			number;            {"number":"zzz"}
			company.type;      {"company":{"type":"zzz"}}
			company.type;      {"company":{"type":{"zzz":1}}}
			lines[1].quantity; {"lines":[{"quantity":1},{"quantity":"zzz"}]}
			lines[1];          {"lines":[{"quantity":1},"zzz"]}
			lines[1].quantity; {"lines":[{"quantity":1},{"quantity":-98765}]}
			""")
	void namesTheWholePathOfAWrongField(String field, String json) {
		var body = assertProblem(post("/test/orders", json), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");

		assertThat(body.get("errors")).asInstanceOf(LIST).extracting(error -> ((Map<?, ?>) error).get("field"))
			.isEqualTo(List.of(field));
		assertThat(body.toString()).doesNotContain("zzz", "-98765", "java");
	}

	@ParameterizedTest
	@ValueSource(strings = { "[]", "5", "" })
	void namesNoFieldWhenTheWholeJsonIsWrong(String json) {
		assertThat(assertProblem(post(json), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR")).containsEntry("errors", List.of());
	}

	@Test
	void hidesAnUnexpectedFailureAndLogsItWithTheSameTraceId(CapturedOutput output) {
		var body = assertProblem(get("/test/unexpected"), HttpStatus.INTERNAL_SERVER_ERROR, "UNEXPECTED_ERROR");

		assertThat(body.toString()).doesNotContain("secret-sql-text", "IllegalStateException");
		assertThat(output).contains("secret-sql-text", (String) body.get("traceId"));
	}

	// PostgreSQL stopped one of two operations that waited for each other: trying again is enough.
	@Test
	void answersBusyToADeadlockAndLeavesAWarning(CapturedOutput output) {
		var body = assertProblem(get("/test/lock-failure/40P01"), HttpStatus.SERVICE_UNAVAILABLE, "BUSY");

		assertThat(body).containsEntry("detail", "Otra operación está en curso y no se guardó nada. Probá de nuevo.")
			.containsEntry("data", null);
		assertThat(body.toString()).doesNotContain("secret-sql-text");
		assertThat(output.toString().lines().filter(line -> line.contains((String) body.get("traceId")))).singleElement()
			.asString()
			.contains(" WARN ", "Deadlock");
		assertThat(output).doesNotContain("secret-sql-text", "Request failed");
	}

	// 40001 is a transaction that could not be serialized: no operation asks for that.
	@Test
	void logsAnyOtherLockFailureAsOurs(CapturedOutput output) {
		var body = assertProblem(get("/test/lock-failure/40001"), HttpStatus.INTERNAL_SERVER_ERROR, "UNEXPECTED_ERROR");

		assertThat(body.toString()).doesNotContain("secret-sql-text");
		assertThat(output).contains("secret-sql-text", (String) body.get("traceId"));
	}

	@Test
	void keepsSecurityExceptionsOfAControllerAs403And401() {
		var denied = assertProblem(get("/test/denied"), HttpStatus.FORBIDDEN, "NOT_ALLOWED");
		var unauthenticated = assertProblem(get("/test/unauthenticated"), HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");

		assertThat(List.of(denied, unauthenticated).toString()).doesNotContain("internal reason");
	}

	@Test
	void answersABusinessExceptionWithItsCodeAndData() {
		var body = assertProblem(get("/test/conflict"), HttpStatus.CONFLICT, "VERSION_CONFLICT");

		assertThat(body).containsEntry("detail", "El producto cambió.").containsEntry("data", Map.of("version", 2));
	}

	@Test
	void answersAnUnknownRouteWith404() {
		var body = assertProblem(get("/test/nothing"), HttpStatus.NOT_FOUND, "NOT_FOUND");

		assertThat(body).containsEntry("instance", "/test/nothing");
	}

	@Test
	void keepsTheStatusOfAFrameworkErrorWithoutACodeOfItsOwn() {
		assertProblem(get("/test/products"), HttpStatus.METHOD_NOT_ALLOWED, "UNEXPECTED_ERROR");
	}

	@Test
	@WithAnonymousUser
	void asksToSignInOnEveryRouteWithoutCreatingASession() {
		for (String uri : new String[] { "/test/conflict", "/test/nothing", "/login", "/logout" }) {
			var result = get(uri);

			assertProblem(result, HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");
			assertThat(result.getRequest().getSession(false)).isNull();
			// The CSRF token travels in its own cookie since the first answer: signing in needs it.
			assertThat(result.getResponse().getCookies()).extracting(Cookie::getName).isSubsetOf("XSRF-TOKEN");
		}
	}

	@Test
	void rejectsAPostWithAMissingOrWrongCsrfToken() {
		assertProblem(mvc.post().uri("/test/products").exchange(), HttpStatus.FORBIDDEN, "INVALID_CSRF");
		assertProblem(mvc.post().uri("/test/products").with(csrf().useInvalidToken()).exchange(),
				HttpStatus.FORBIDDEN, "INVALID_CSRF");
	}

	@Test
	void answersARequestRejectedByTheFirewall() {
		assertProblem(get("/test/conflict;x=1"), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
	}

	@Test
	void answersAPathThatIsNotAValidUri() {
		// Given as a URI: the String form would be normalized before it reaches the application.
		var result = mvc.get().uri(URI.create("http://localhost//")).exchange();

		assertThat(result.getRequest().getRequestURI()).isEqualTo("//");
		assertProblem(result, HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
	}

	private MvcTestResult get(String uri) {
		return mvc.get().uri(uri).exchange();
	}

	private MvcTestResult post(String json) {
		return post("/test/products", json);
	}

	private MvcTestResult post(String uri, String json) {
		return mvc.post().uri(uri).with(csrf())
			.contentType(MediaType.APPLICATION_JSON).content(json).exchange();
	}

	/** Checks what every error of the API must have and returns the body. */
	@SuppressWarnings("unchecked")
	private static Map<String, Object> assertProblem(MvcTestResult result, HttpStatus status, String code) {
		assertThat(result).hasStatus(status).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		Map<String, Object> body = (Map<String, Object>) assertThat(result).bodyJson().convertTo(Map.class).actual();
		assertThat(body).containsEntry("code", code)
			.containsEntry("status", status.value())
			.containsEntry("type", "about:blank")
			.containsKeys("title", "detail", "instance", "data");
		assertThat((String) body.get("traceId")).matches("[0-9a-f]{32}");
		assertThat(body.containsKey("errors")).isEqualTo(status == HttpStatus.BAD_REQUEST);
		return body;
	}

	@RestController
	static class FailingController {

		@GetMapping("/test/unexpected")
		void unexpected() {
			throw new IllegalStateException("secret-sql-text");
		}

		@GetMapping("/test/lock-failure/{state}")
		void lockFailure(@PathVariable String state) {
			throw new CannotAcquireLockException("secret-sql-text",
					new LockAcquisitionException("", new SQLException("", state)));
		}

		@GetMapping("/test/denied")
		void denied() {
			throw new AccessDeniedException("internal reason");
		}

		@GetMapping("/test/unauthenticated")
		void unauthenticated() {
			throw new BadCredentialsException("internal reason");
		}

		@GetMapping("/test/conflict")
		void conflict() {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT, "El producto cambió.", Map.of("version", 2));
		}

		@GetMapping("/test/products/search")
		void search(@Valid Filter filter) {
		}

		@GetMapping("/test/products/{id}")
		void find(@PathVariable Long id) {
		}

		@GetMapping("/test/operations")
		void operate(@RequestHeader("Idempotency-Key") UUID key) {
		}

		@PostMapping("/test/products")
		void create(@Valid @RequestBody Product product) {
		}

		@PostMapping("/test/orders")
		void order(@Valid @RequestBody Order order) {
		}

		record Order(Integer number, Company company, List<@Valid Line> lines) {
		}

		record Company(Status type) {
		}

		record Line(@Positive(message = "Tiene que ser mayor a cero") int quantity) {
		}

		record Filter(int page, Status status) {
		}

		enum Status {
			ACTIVE
		}

		record Product(@NotBlank(message = "Falta el nombre") String name,
				@Positive(message = "Tiene que ser mayor a cero") int price) {
		}

	}

}
