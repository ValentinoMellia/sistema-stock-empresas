package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "API_DOCS=true")
class ApiDocsOnTest extends AbstractApiTest {

	private static final String PRODUCT = """
			{"code": "A1", "name": "Gaseosa", "barcode": "7790000000010", "initialStock": 3}
			""";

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
