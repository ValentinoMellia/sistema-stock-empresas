package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springdoc.core.service.OpenAPIService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "API_DOCS=true")
class ApiDocsOnTest extends AbstractApiTest {

	private static final String PRODUCT = """
			{"code": "A1", "name": "Gaseosa", "barcode": "7790000000010", "initialStock": 3}
			""";

	@Autowired
	private OpenAPIService specifications;

	@ParameterizedTest
	@ValueSource(strings = { "/v3/api-docs", "/v3/api-docs/swagger-config", "/swagger-ui/index.html",
			"/swagger-ui/swagger-ui-bundle.js" })
	void isOpenWithoutASession(String address) {
		assertThat(browser.get(address).status()).isEqualTo(200);
	}

	@Test
	void sendsThePageFromItsShortAddress() {
		var answer = browser.get("/swagger-ui.html").response();

		assertThat(answer.statusCode()).isEqualTo(302);
		assertThat(answer.headers().firstValue("Location")).hasValue("/swagger-ui/index.html");
	}

	@Test
	void keepsThePrivateOperationsClosed() {
		assertThat(browser.get("/api/v1/products").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.send("POST", "/v3/api-docs", "").status()).isIn(401, 403);
	}

	@Test
	void thePageRepeatsTheCsrfCookieInTheHeader() {
		String script = browser.get("/swagger-ui/swagger-initializer.js").response().body();

		assertThat(script).contains("XSRF-TOKEN", "X-XSRF-TOKEN");
	}

	/** springdoc builds and keeps one specification for each language it is asked in. */
	@Test
	void doesNotKeepASpecificationForEachLanguageAsked() {
		for (String language : List.of("fr", "ja", "ko", "zz-ZZ")) {
			assertThat(askedIn(language)).isEqualTo(200);
		}

		assertThat(List.of("fr", "ja", "ko", "zz-ZZ"))
			.allSatisfy(language -> assertThat(specifications.getCachedOpenAPI(Locale.forLanguageTag(language)))
				.as(language).isNull());
	}

	private int askedIn(String language) {
		var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v3/api-docs"))
			.header("Accept-Language", language)
			.build();
		try (var client = HttpClient.newHttpClient()) {
			return client.send(request, BodyHandlers.discarding()).statusCode();
		}
		catch (IOException | InterruptedException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@Test
	void stillAsksForTheCsrfHeader() {
		browser.signIn(EMAIL, PASSWORD);

		var answer = browser.sendWithoutCsrf("POST", "/api/v1/products", PRODUCT);

		assertThat(answer.error()).isEqualTo("403 INVALID_CSRF");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM product", Integer.class)).isZero();
		assertThat(browser.send("POST", "/api/v1/products", PRODUCT).body()).containsEntry("code", "A1");
		assertThat(jdbc.queryForMap("SELECT code, stock FROM product"))
			.containsExactlyInAnyOrderEntriesOf(Map.of("code", "A1", "stock", 3));
	}

}
