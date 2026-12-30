package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.stockempresas.Browser.Answer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What /v3/api-docs says about the API, and the permissions that every operation in it has. */
@TestPropertySource(properties = "API_DOCS=true")
class ApiSpecificationTest extends AbstractApiTest {

	/** AbstractAccountTest declares controllers to try permissions, and every context finds them. */
	private static final String OF_THE_TESTS = " /test/";

	/** Such as INVALID_STATUS or BUSY, as ErrorCode writes them. */
	private static final Pattern ERROR_CODE = Pattern.compile("\\b(?:[A-Z]+(?:_[A-Z]+)+|BUSY)\\b");

	/** Written by hand, the same as in SecurityConfig: opening one more operation has to make a test fail. */
	private static final Set<String> PUBLIC = Set.of("POST /api/v1/session", "POST /api/v1/session/code",
			"POST /api/v1/session/code/resend", "POST /api/v1/registrations", "POST /api/v1/email-confirmations",
			"POST /api/v1/email-confirmations/resend", "POST /api/v1/invitations/check",
			"POST /api/v1/invitations/accept", "POST /api/v1/password-resets",
			"POST /api/v1/password-resets/confirmations");

	/**
	 * Has every field that some operation asks for, so each one gets past its validation and reaches the
	 * permission. A new one that asks for another field answers 400 until it is added here.
	 */
	private static final String VALID_BODY = """
			{"name": "Gaseosa", "email": "nuevo@prueba.example", "role": "OPERATOR", "companyId": 1,
			"lastSeenId": 0, "code": "A1", "barcode": "7790000000010", "price": 1, "version": 0, "published": true,
			"type": "INBOUND", "quantity": 1, "newStock": 1, "seenStock": 0, "reason": "Motivo", "supplierId": 1,
			"destinationId": 1, "lines": [{"productId": 1, "lineId": 1, "quantity": 1, "seenPrice": 1}]}
			""";

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping mappings;

	private JsonNode specification;

	@BeforeEach
	void readTheSpecification() {
		specification = new JsonMapper().readTree(browser.get("/v3/api-docs").response().body());
	}

	@Test
	void hasEveryOperationOfTheApiAndNoOther() {
		var mapped = new TreeSet<String>();
		mappings.getHandlerMethods().forEach((mapping, handler) -> {
			if (handler.getBeanType().getPackageName().startsWith("com.stockempresas")) {
				mapping.getMethodsCondition().getMethods().forEach(method -> mapping.getPathPatternsCondition()
					.getPatternValues().forEach(path -> mapped.add(method.name() + " " + path)));
			}
		});

		mapped.removeIf(operation -> operation.contains(OF_THE_TESTS));

		assertThat(operations().keySet()).isNotEmpty().containsExactlyElementsOf(mapped);
	}

	// AbstractApiTest raises the limits of requests, so no 429 gets in the way.
	@Test
	void asksToSignInForEveryOperationThatIsNotPublic() {
		assertThat(operations().keySet()).containsAll(PUBLIC);
		// Gives the CSRF token: without it, a change would be refused for another reason.
		browser.get("/api/v1/session");
		assertThat(browser.cookie("XSRF-TOKEN")).isNotBlank();
		var before = DemoWorld.snapshot(jdbc);

		var answers = new TreeMap<String, String>();
		operations().keySet().stream().filter(name -> !PUBLIC.contains(name)).forEach(name -> {
			var method = name.substring(0, name.indexOf(' '));
			answers.put(name, outcome(browser.send(method, address(name), "{}")));
		});

		assertThat(answers).isNotEmpty()
			.allSatisfy((name, answer) -> assertThat(answer).as(name).isEqualTo("401 SESSION_REQUIRED"));
		assertThat(DemoWorld.snapshot(jdbc)).isEqualTo(before);
	}

	@Test
	void refusesEveryChangeWithoutTheCsrfToken() {
		assertThat(browser.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		var before = DemoWorld.snapshot(jdbc);

		var answers = new TreeMap<String, String>();
		operations().keySet().stream().filter(name -> !name.startsWith("GET ")).forEach(name -> {
			var method = name.substring(0, name.indexOf(' '));
			answers.put(name, outcome(browser.sendWithoutCsrf(method, address(name), "{}")));
		});

		assertThat(answers).isNotEmpty()
			.allSatisfy((name, answer) -> assertThat(answer).as(name).isEqualTo("403 INVALID_CSRF"));
		assertThat(DemoWorld.snapshot(jdbc)).isEqualTo(before);
		// Signing out is one of them: the session is still there.
		assertThat(browser.get("/api/v1/session").status()).isEqualTo(200);
	}

	/** The platform account has no company, so only a missing @PreAuthorize would let it in. */
	@Test
	void keepsThePlatformAccountOutOfTheOperationsOfACompany() {
		var platform = signedInAsPlatform();
		var before = DemoWorld.snapshot(jdbc);

		var answers = new TreeMap<String, String>();
		operations().keySet()
			.stream()
			// The session is of every account, and /platform is its own.
			.filter(name -> !PUBLIC.contains(name) && !name.contains(" /api/v1/session")
					&& !name.contains(" /api/v1/platform/"))
			.forEach(name -> {
				var method = name.substring(0, name.indexOf(' '));
				// Only the removal of a member asks for something in the address.
				var query = method.equals("DELETE") ? "?status=ACTIVE" : "";
				var body = name.equals("PUT /api/v1/company/settings")
						// Its "type" is the one of the company, not the one of a stock movement.
						? "{\"type\": \"RETAILER\", \"sellsToCompanies\": true, \"delivers\": true}"
						: VALID_BODY;
				answers.put(name, outcome(platform.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), method,
						address(name) + query, body)));
			});

		assertThat(answers).isNotEmpty()
			.allSatisfy((name, answer) -> assertThat(answer).as(name).isEqualTo("403 NOT_ALLOWED"));
		assertThat(DemoWorld.snapshot(jdbc)).isEqualTo(before);
	}

	@Test
	void showsTheFiltersAndThePageAsSeparateOptionalParameters() {
		var parameters = operation("GET /api/v1/products").path("parameters");

		assertThat(parameters).extracting(parameter -> parameter.path("name").asString())
			.containsExactlyInAnyOrder("q", "published", "withoutStock", "page", "size", "sort");
		assertThat(parameters).allSatisfy(parameter -> {
			assertThat(parameter.path("in").asString()).isEqualTo("query");
			assertThat(parameter.path("required").asBoolean(false)).isFalse();
		});
	}

	@Test
	void doesNotShowWhatTheSessionKeeps() {
		assertThat(operation("POST /api/v1/session/code").path("parameters")).isEmpty();
		assertThat(operation("POST /api/v1/session/code/resend").path("parameters")).isEmpty();
		assertThat(specification.toString()).doesNotContain("PendingSignIn");
	}

	@Test
	void keepsTheThreeKindsOfLineApart() {
		var sent = schema(operation("POST /api/v1/shipments").at("/requestBody/content/application~1json/schema"));
		var created = schema(operation("POST /api/v1/shipments").at("/responses/201/content/application~1json/schema"));
		var seen = schema(operation("GET /api/v1/shipments/{id}").at("/responses/200/content/application~1json/schema"));

		assertThat(lineFields(sent)).containsExactlyInAnyOrder("productId", "quantity");
		assertThat(lineFields(created)).containsExactlyInAnyOrder("id", "name", "barcode", "unitPrice", "sentQuantity");
		assertThat(lineFields(seen)).containsExactlyInAnyOrder("id", "name", "ownName", "barcode", "unitPrice",
				"sentQuantity", "receivedQuantity", "differenceReason");
	}

	@Test
	void documentsTheErrorsOfEveryOperation() {
		assertThat(operations()).isNotEmpty().allSatisfy((name, operation) -> {
			var responses = operation.path("responses");
			assertThat(responses.propertyNames()).as(name)
				.contains("400", "401", "403", "404", "409", "422", "429", "503")
				// And only one answer that is not an error: the one of success.
				.hasSize(9);
			for (String status : Set.of("400", "401", "403", "404", "409", "422", "429", "503")) {
				var problem = schema(responses.path(status).at("/content/application~1problem+json/schema"));
				assertThat(problem.path("properties").propertyNames()).as(name + " " + status)
					.contains("code", "traceId", "data");
			}
		});
	}

	/** The codes of each operation are exactly these, so none is missing and none is promised in vain. */
	@Test
	void saysWhoCanUseEachOperationOfShipmentsAndProductsAndItsBusinessErrors() {
		var codes = new LinkedHashMap<String, Set<String>>();
		codes.put("GET /api/v1/shipments", Set.of());
		codes.put("GET /api/v1/shipments/{id}", Set.of());
		codes.put("POST /api/v1/shipments", Set.of("COMPANY_DOES_NOT_SELL", "COMPANY_SUSPENDED", "NOT_ENOUGH_STOCK",
				"BARCODE_REQUIRED", "KEY_REUSED", "BUSY"));
		codes.put("POST /api/v1/shipments/{id}/count",
				Set.of("VERSION_CONFLICT", "INVALID_STATUS", "OTHER_COMPANY_SUSPENDED", "BUSY"));
		codes.put("POST /api/v1/shipments/{id}/reject",
				Set.of("VERSION_CONFLICT", "INVALID_STATUS", "OTHER_COMPANY_SUSPENDED", "OTHER_COMPANY_LIMIT", "BUSY"));
		codes.put("POST /api/v1/shipments/{id}/accept-difference",
				Set.of("VERSION_CONFLICT", "INVALID_STATUS", "OTHER_COMPANY_SUSPENDED", "OTHER_COMPANY_LIMIT", "BUSY"));
		codes.put("POST /api/v1/shipments/{id}/reject-difference",
				Set.of("VERSION_CONFLICT", "INVALID_STATUS", "OTHER_COMPANY_SUSPENDED", "BUSY"));
		codes.put("GET /api/v1/products", Set.of());
		codes.put("POST /api/v1/products", Set.of("CODE_TAKEN", "BARCODE_TAKEN"));
		codes.put("GET /api/v1/products/{id}", Set.of());
		codes.put("PUT /api/v1/products/{id}", Set.of("CODE_TAKEN", "BARCODE_TAKEN", "VERSION_CONFLICT", "BUSY"));
		codes.put("PUT /api/v1/products/{id}/price", Set.of("VERSION_CONFLICT", "BUSY"));
		codes.put("PUT /api/v1/products/{id}/publication",
				Set.of("COMPANY_DOES_NOT_SELL", "COMPANY_SUSPENDED", "PRICE_REQUIRED", "VERSION_CONFLICT", "BUSY"));
		codes.put("GET /api/v1/products/{id}/price-changes", Set.of());
		codes.put("GET /api/v1/products/{id}/movements", Set.of());
		codes.put("POST /api/v1/products/{id}/movements", Set.of("NOT_ENOUGH_STOCK", "KEY_REUSED", "BUSY"));
		codes.put("POST /api/v1/products/{id}/corrections",
				Set.of("STOCK_CHANGED", "BELOW_RESERVED", "VERSION_CONFLICT", "KEY_REUSED", "BUSY"));

		assertWhoAndCodes(codes, "/api/v1/shipments", "/api/v1/products");
	}

	/** As with shipments: the codes of each operation are exactly these. */
	@Test
	void saysWhoCanUseEachOperationOfPurchasesAndItsBusinessErrors() {
		var codes = new LinkedHashMap<String, Set<String>>();
		codes.put("GET /api/v1/purchases", Set.of());
		codes.put("GET /api/v1/purchases/{id}", Set.of());
		codes.put("POST /api/v1/purchases",
				Set.of("PRICE_CHANGED", "PRODUCT_UNAVAILABLE", "KEY_REUSED", "BUSY"));
		codes.put("PUT /api/v1/purchases/{id}/lines",
				Set.of("PRICE_CHANGED", "PRODUCT_UNAVAILABLE",
						"VERSION_CONFLICT", "INVALID_STATUS", "OTHER_COMPANY_SUSPENDED", "BUSY"));
		codes.put("POST /api/v1/purchases/{id}/accept",
				Set.of("COMPANY_DOES_NOT_SELL", "NOT_ENOUGH_STOCK",
						"VERSION_CONFLICT", "INVALID_STATUS", "OTHER_COMPANY_SUSPENDED", "BUSY"));
		codes.put("POST /api/v1/purchases/{id}/adjust",
				Set.of("COMPANY_DOES_NOT_SELL", "NOT_ENOUGH_STOCK",
						"VERSION_CONFLICT", "INVALID_STATUS", "OTHER_COMPANY_SUSPENDED", "BUSY"));
		codes.put("POST /api/v1/purchases/{id}/reject",
				Set.of("COMPANY_DOES_NOT_SELL", "VERSION_CONFLICT",
						"INVALID_STATUS", "OTHER_COMPANY_SUSPENDED", "BUSY"));
		codes.put("POST /api/v1/purchases/{id}/confirm-adjustment",
				Set.of("VERSION_CONFLICT", "INVALID_STATUS",
						"OTHER_COMPANY_SUSPENDED", "BUSY"));
		codes.put("POST /api/v1/purchases/{id}/cancel",
				Set.of("VERSION_CONFLICT", "INVALID_STATUS",
						"OTHER_COMPANY_SUSPENDED", "BUSY"));
		codes.put("POST /api/v1/purchases/{id}/hold",
				Set.of("COMPANY_DOES_NOT_SELL", "VERSION_CONFLICT",
						"INVALID_STATUS", "OTHER_COMPANY_SUSPENDED", "BUSY"));
		codes.put("POST /api/v1/purchases/{id}/dispatch",
				Set.of("COMPANY_DOES_NOT_SELL", "BARCODE_REQUIRED",
						"KEY_REUSED", "VERSION_CONFLICT", "INVALID_STATUS", "OTHER_COMPANY_SUSPENDED", "BUSY"));

		assertWhoAndCodes(codes, "/api/v1/purchases");
	}

	@Test
	void saysWhoCanUseTheSettingsOfTheCompanyAndTheirBusinessErrors() {
		assertWhoAndCodes(Map.of("GET /api/v1/company/settings", Set.of(), "PUT /api/v1/company/settings",
				Set.of("OPEN_PURCHASES", "BUSY")), "/api/v1/company/settings");
	}

	@Test
	void saysWhoCanUseThePlatformAndItsBusinessErrors() {
		assertWhoAndCodes(Map.of("GET /api/v1/platform/companies", Set.of(), "POST /api/v1/platform/companies/{id}/suspend",
				Set.of("INVALID_STATUS", "BUSY"), "POST /api/v1/platform/companies/{id}/reactivate",
				Set.of("INVALID_STATUS", "BUSY")), "/api/v1/platform/");
	}

	@Test
	void showsTheLimitOfLinesOfAShipment() {
		for (String name : Set.of("POST /api/v1/shipments", "POST /api/v1/shipments/{id}/count")) {
			var request = schema(operation(name).at("/requestBody/content/application~1json/schema"));

			assertThat(request.at("/properties/lines/maxItems").asInt()).as(name).isEqualTo(100);
		}
	}

	@Test
	void saysWhatTheVersionOfAPurchaseIsFor() {
		var versions = new LinkedHashMap<String, JsonNode>();
		for (String action : Set.of("accept", "reject", "adjust", "confirm-adjustment", "cancel", "hold", "dispatch")) {
			var name = "POST /api/v1/purchases/{id}/" + action;
			versions.put(name, operation(name).at("/requestBody/content/application~1json/schema"));
		}
		versions.put("PUT /api/v1/purchases/{id}/lines",
				operation("PUT /api/v1/purchases/{id}/lines").at("/requestBody/content/application~1json/schema"));
		versions.put("GET /api/v1/purchases/{id}",
				operation("GET /api/v1/purchases/{id}").at("/responses/200/content/application~1json/schema"));

		versions.forEach((name, body) -> assertThat(schema(body).at("/properties/version/description").asString(""))
			.as(name)
			.contains("VERSION_CONFLICT"));
	}

	@Test
	void showsTheTypesThatTheTwoFactorRequestAccepts() {
		var request = schema(
				operation("PUT /api/v1/session/two-factor").at("/requestBody/content/application~1json/schema"));

		assertThat(request.at("/properties/enabled/type").asString("")).isEqualTo("boolean");
		assertThat(request.at("/properties/password/type").asString("")).isEqualTo("string");
	}

	@Test
	void showsTheLimitOfLinesOfAPurchase() {
		for (String name : Set.of("POST /api/v1/purchases", "PUT /api/v1/purchases/{id}/lines",
				"POST /api/v1/purchases/{id}/adjust")) {
			var request = schema(operation(name).at("/requestBody/content/application~1json/schema"));

			assertThat(request.at("/properties/lines/maxItems").asInt()).as(name).isEqualTo(100);
		}
	}

	@Test
	void explainsTheIdempotencyKeyOnlyWhereItIsAskedFor() {
		var keys = new LinkedHashMap<String, JsonNode>();
		operations().forEach((name, operation) -> operation.path("parameters").forEach(parameter -> {
			if (parameter.path("name").asString().equals("Idempotency-Key")) {
				keys.put(name, parameter);
			}
		}));

		assertThat(keys.keySet()).containsExactlyInAnyOrder("POST /api/v1/products/{id}/movements",
				"POST /api/v1/products/{id}/corrections", "POST /api/v1/shipments", "POST /api/v1/purchases",
				"POST /api/v1/purchases/{id}/dispatch");
		assertThat(keys.values()).allSatisfy(key -> {
			assertThat(key.path("in").asString()).isEqualTo("header");
			assertThat(key.path("required").asBoolean()).isTrue();
			assertThat(key.at("/schema/format").asString()).isEqualTo("uuid");
			assertThat(key.path("example").asString()).matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
			assertThat(key.path("description").asString()).contains("lo ya creado",
					"sin hacer la operación de nuevo", "KEY_REUSED", "422", "400");
		});
	}

	/** Asked to the server, so a new list that cannot be ordered and still offers "sort" makes this fail. */
	@Test
	void offersSortOnlyWhereTheListCanBeOrdered() {
		browser.signIn(EMAIL, PASSWORD);
		var platform = signedInAsPlatform();
		var lists = operations().entrySet()
			.stream()
			.filter(operation -> operation.getKey().startsWith("GET ") && names(operation.getValue()).contains("page"))
			.toList();

		assertThat(lists).hasSizeGreaterThan(5).allSatisfy(list -> {
			var path = address(list.getKey());
			var who = path.contains("/platform/") ? platform : browser;
			var answer = who.get(path + "?sort=zzz").response();
			// Anything else, such as a 403 or a 404, would pass without having looked at "sort".
			assertThat(answer.statusCode()).as(list.getKey()).isEqualTo(400);
			var refused = answer.body().contains("Esta lista no se puede ordenar");
			assertThat(names(list.getValue()).contains("sort")).as(list.getKey()).isEqualTo(!refused);
		});
	}

	@Test
	void describesTheErrorsInSpanish() {
		var responses = operation("GET /api/v1/products").path("responses");

		assertThat(Stream.of("400", "401", "403", "404", "409", "422", "429", "503")
			.map(status -> responses.path(status).path("description").asString())).containsExactly(
					"Hay un dato mal o falta.",
					"Falta ingresar, venció la sesión o los datos de ingreso no sirven. También si, con la sesión abierta, la "
							+ "empresa quedó suspendida, el usuario desactivado o cambió la contraseña.",
					"No lo puede hacer quien llama. Puede quien dice «Quién puede» en la operación, con el mail confirmado "
							+ "y, si cambia algo, el encabezado CSRF. Al ingresar, también si la empresa está suspendida.", "No existe, o es de otra empresa.",
					"Choca con cómo está ahora.", "La misma Idempotency-Key con otro contenido.",
					"Demasiados pedidos: esperar lo que dice Retry-After.",
					"No se pudo en este momento: probar de nuevo.");
	}

	/** "paths" are all the ones that "codes" has to cover: a new operation under them makes this fail. */
	private void assertWhoAndCodes(Map<String, Set<String>> codes, String... paths) {
		assertThat(operations().keySet().stream().filter(name -> Stream.of(paths).anyMatch(name::contains)))
			.containsExactlyInAnyOrderElementsOf(codes.keySet());
		codes.forEach((name, expected) -> {
			var description = operation(name).path("description").asString("");
			assertThat(description).as(name).contains("Quién puede:");
			assertThat(ERROR_CODE.matcher(description).results().map(MatchResult::group).distinct()).as(name)
				.containsExactlyInAnyOrderElementsOf(expected);
		});
	}

	private Collection<String> names(JsonNode operation) {
		return operation.path("parameters").valueStream().map(parameter -> parameter.path("name").asString()).toList();
	}

	@Test
	void documentsEveryOperation() {
		var tags = new TreeMap<String, String>();
		specification.path("tags").forEach(tag -> tags.put(tag.path("name").asString(),
				tag.path("description").asString("")));

		assertThat(operations().entrySet()).isNotEmpty().allSatisfy(operation -> {
			assertThat(operation.getValue().path("summary").asString("")).as(operation.getKey()).isNotBlank();
			assertThat(operation.getValue().path("description").asString("")).as(operation.getKey())
				.contains("Quién puede:");
			var tag = operation.getValue().at("/tags/0").asString();
			assertThat(tags.get(tag)).as("tag %s of %s", tag, operation.getKey()).isNotBlank();
		});
	}

	/** Each operation by its method and path, such as "GET /api/v1/products". */
	private Map<String, JsonNode> operations() {
		var operations = new TreeMap<String, JsonNode>();
		specification.path("paths").properties().forEach(path -> path.getValue().properties().forEach(
				method -> operations.put(method.getKey().toUpperCase() + " " + path.getKey(), method.getValue())));
		operations.keySet().removeIf(operation -> operation.contains(OF_THE_TESTS));
		return operations;
	}

	private Browser signedInAsPlatform() {
		insertUser(null, "sol@prueba.example", "PLATFORM_ADMIN");
		var platform = new Browser(port);
		assertThat(platform.signIn("sol@prueba.example", PASSWORD).status()).isEqualTo(200);
		return platform;
	}

	/** The path of "GET /api/v1/products/{id}", with an id that does not exist. */
	private static String address(String name) {
		return name.substring(name.indexOf(' ') + 1).replaceAll("\\{[^}]+}", "999999");
	}

	/** An answer that is not an error may have no body to read a code from. */
	private static String outcome(Answer answer) {
		return answer.status() < 400 ? String.valueOf(answer.status()) : answer.error();
	}

	private JsonNode operation(String name) {
		assertThat(operations()).containsKey(name);
		return operations().get(name);
	}

	/** Follows the "$ref" to the components. */
	private JsonNode schema(JsonNode schema) {
		assertThat(schema.has("$ref")).as("a reference to a schema: %s", schema).isTrue();
		return specification.at(schema.path("$ref").asString().substring(1));
	}

	private Collection<String> lineFields(JsonNode owner) {
		return schema(owner.at("/properties/lines/items")).path("properties").propertyNames();
	}

}
