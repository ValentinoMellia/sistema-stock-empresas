package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Off, the address of the specification is like any other: it is not counted. */
@TestPropertySource(properties = "app.rate-limit.sign-in.requests=1")
class ApiDocsOffLimitTest extends AbstractApiTest {

	@Test
	void doesNotCountTheSpecification() {
		for (int request = 0; request < 3; request++) {
			assertThat(browser.get("/v3/api-docs").error()).isEqualTo("401 SESSION_REQUIRED");
		}
	}

}
