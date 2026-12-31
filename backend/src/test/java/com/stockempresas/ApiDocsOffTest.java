package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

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

	/** The jar of Swagger UI also carries the original page, which Spring Boot would serve by itself. */
	@Test
	void doesNotServeThePageFromItsJar() throws IOException {
		browser.signIn(EMAIL, PASSWORD);
		var jar = PropertiesLoaderUtils.loadAllProperties("META-INF/maven/org.webjars/swagger-ui/pom.properties");
		var page = "swagger-ui/" + jar.getProperty("version") + "/index.html";

		// With a version that the jar does not have, the 404 would prove nothing.
		assertThat(new ClassPathResource("META-INF/resources/webjars/" + page).exists()).isTrue();
		assertThat(browser.get("/webjars/" + page).response().statusCode()).isEqualTo(404);
	}

	@Test
	void changesNoOtherPermission() {
		assertThat(browser.get("/api/v1/products").error()).isEqualTo("401 SESSION_REQUIRED");
	}

}
