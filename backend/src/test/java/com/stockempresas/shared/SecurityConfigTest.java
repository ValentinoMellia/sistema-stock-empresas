package com.stockempresas.shared;

import static com.stockempresas.shared.ApiExceptionHandlerTest.assertProblem;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

// Same configuration as ApiExceptionHandlerTest, so Spring reuses one context for both.
@WebMvcTest(controllers = ApiExceptionHandlerTest.FailingController.class)
@Import({ SecurityConfig.class, ApiExceptionHandlerTest.FailingController.class })
class SecurityConfigTest {

	@Autowired
	MockMvcTester mvc;

	@Test
	void asksToSignInOnEveryRouteWithoutCreatingASession() {
		for (String uri : new String[] { "/test/conflict", "/test/nothing", "/login", "/logout" }) {
			var result = mvc.get().uri(uri).exchange();

			assertProblem(result, HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");
			assertThat(result.getRequest().getSession(false)).isNull();
			assertThat(result.getResponse().getCookies()).isEmpty();
		}
	}

	@Test
	void rejectsAPostWithAMissingOrWrongCsrfToken() {
		var signedIn = user("someone");

		assertProblem(mvc.post().uri("/test/products").with(signedIn).exchange(),
				HttpStatus.FORBIDDEN, "INVALID_CSRF");
		assertProblem(mvc.post().uri("/test/products").with(signedIn).with(csrf().useInvalidToken()).exchange(),
				HttpStatus.FORBIDDEN, "INVALID_CSRF");
	}

	@Test
	void answersARequestRejectedByTheFirewall() {
		var result = mvc.get().uri("/test/conflict;x=1").exchange();

		assertProblem(result, HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
	}

}
