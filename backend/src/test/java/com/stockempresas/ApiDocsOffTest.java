package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The documentation is off unless API_DOCS turns it on. */
class ApiDocsOffTest extends AbstractApiTest {

	@ParameterizedTest
	@ValueSource(strings = { "/v3/api-docs", "/v3/api-docs/swagger-config", "/swagger-ui.html",
			"/swagger-ui/index.html" })
	void answersLikeAnyUnknownAddressWithoutASession(String address) {
		assertThat(browser.get(address).error()).isEqualTo(browser.get("/unknown").error())
			.isEqualTo("401 SESSION_REQUIRED");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/v3/api-docs", "/swagger-ui.html", "/swagger-ui/index.html" })
	void doesNotExistForWhoeverSignedInEither(String address) {
		browser.signIn(EMAIL, PASSWORD);

		assertThat(browser.get(address).error()).isEqualTo("404 NOT_FOUND");
	}

	@Test
	void changesNoOtherPermission() {
		assertThat(browser.get("/api/v1/products").error()).isEqualTo("401 SESSION_REQUIRED");
	}

}
