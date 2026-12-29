package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** The specification is open to anyone, so it has the limit by address of the sign in, counted apart. */
@TestPropertySource(properties = { "API_DOCS=true", "app.rate-limit.sign-in.requests=4" })
class ApiDocsLimitTest extends AbstractApiTest {

	@Test
	void limitsTheSpecificationWithoutSpendingItOnThePageOrOnTheSignIn() {
		for (int opening = 0; opening < 3; opening++) {
			for (String file : new String[] { "/swagger-ui/index.html", "/swagger-ui/swagger-ui-bundle.js" }) {
				assertThat(browser.get(file).status()).as(file).isEqualTo(200);
			}
		}
		for (int opening = 0; opening < 2; opening++) {
			assertThat(browser.get("/v3/api-docs/swagger-config").status()).isEqualTo(200);
			assertThat(browser.get("/v3/api-docs").status()).isEqualTo(200);
		}

		var refused = browser.get("/v3/api-docs");

		assertThat(refused.error()).isEqualTo("429 TOO_MANY_REQUESTS");
		assertThat(refused.response().headers().firstValue("Retry-After")).isPresent();
		assertThat(browser.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
	}

}
