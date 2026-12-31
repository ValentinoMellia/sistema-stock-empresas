package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletContext;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;

import com.stockempresas.Browser;

// The application remembers the unknown emails that failed: each test has its own.
class SignInTest extends AbstractAccountTest {

	private static final String SESSION = "/api/v1/session";

	@Test
	void signsInAndSaysWhoIAm(@Autowired ServletContext server) {
		assertThat(browser.get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");

		var answer = browser.signIn("  LUCIA@prueba.example ", PASSWORD);

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(Map.of("name", "Lucía Prueba", "role", "ADMIN",
				"company", "Distribuidora de prueba", "sellsToCompanies", true, "twoFactor", false));
		assertThat(browser.get(SESSION).body()).isEqualTo(answer.body());
		assertThat(answer.response().headers().allValues("Set-Cookie"))
			.anySatisfy(cookie -> assertThat(cookie).startsWith("JSESSIONID=").contains("HttpOnly", "SameSite=Lax"));
		assertThat(server.getSessionTimeout()).isEqualTo(30);
	}

	@Test
	void signsInThePlatformAdministratorWithoutACompany() {
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");

		assertThat(browser.signIn("platform@prueba.example", PASSWORD).body())
			.containsEntry("role", "PLATFORM_ADMIN").containsEntry("company", null).containsEntry("sellsToCompanies", false);
	}

	@Test
	void changesTheSessionIdOnEverySignIn() {
		browser.signIn(EMAIL, PASSWORD);
		String before = browser.cookie("JSESSIONID");

		browser.signIn(EMAIL, PASSWORD);

		assertThat(browser.cookie("JSESSIONID")).isNotNull().isNotEqualTo(before);
		var stolen = new Browser(port);
		stolen.setSession(before);
		assertThat(stolen.get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
	}

	@Test
	void answersTheSameToAnUnknownEmailAWrongPasswordAndADeactivatedUser() {
		var unknown = rejected("unknown@prueba.example", PASSWORD);
		var wrong = rejected(EMAIL, "wrong");
		jdbc.update("UPDATE app_user SET active = false WHERE id = ?", userId);
		var deactivated = rejected(EMAIL, PASSWORD);

		assertThat(unknown).containsEntry("code", "BAD_CREDENTIALS").containsEntry("status", 401);
		assertThat(wrong).isEqualTo(unknown);
		assertThat(deactivated).isEqualTo(unknown);
		// If only the wrong password counted, the 429 would tell them apart.
		assertThat(attempts()).containsEntry("failed_attempts", 2);
	}

	// Without this comparison, a quick answer would tell that the email has no account.
	@Test
	void comparesAHashEvenWhenTheEmailIsUnknown() {
		browser.signIn("compared@prueba.example", PASSWORD);

		verify(passwords).matches(eq(PASSWORD), startsWith("{bcrypt}$2a$10$"));
	}

	@Test
	void saysThatTheEmailIsNotConfirmedOnlyWithTheRightPassword() {
		jdbc.update("UPDATE app_user SET email_confirmed_at = NULL WHERE id = ?", userId);

		assertThat(rejected(EMAIL, PASSWORD)).containsEntry("code", "EMAIL_NOT_CONFIRMED").containsEntry("status", 403);
		assertThat(rejected(EMAIL, "wrong")).containsEntry("code", "BAD_CREDENTIALS").containsEntry("status", 401);
	}

	@Test
	void saysWhyTheCompanyIsSuspendedOnlyWithTheRightPassword() {
		suspendCompany();

		assertThat(rejected(EMAIL, PASSWORD)).containsEntry("code", "COMPANY_SUSPENDED").containsEntry("status", 403)
			.containsEntry("detail", "Tu empresa está suspendida.").containsEntry("data", Map.of("reason", "Falta de pago"));
		assertThat(rejected(EMAIL, "wrong")).containsEntry("code", "BAD_CREDENTIALS").containsEntry("data", null);
	}

	@Test
	void reportsEveryMissingOrInvalidField() {
		for (var answer : List.of(browser.signIn(" ", " "), browser.send("POST", SESSION, "{}"))) {
			assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
			assertThat(answer.body().get("errors")).asInstanceOf(LIST).containsExactlyInAnyOrder(
					Map.of("field", "email", "message", "Falta el mail"),
					Map.of("field", "password", "message", "Falta la contraseña"));
		}
		// PostgreSQL cannot store this character: without the check it would be a 500.
		assertThat(browser.signIn("lucia\0@prueba.example", PASSWORD).error()).isEqualTo("400 VALIDATION_ERROR");
	}

	// Anyone can call the sign in, so a huge body must not fill the memory.
	@Test
	void rejectsABodyOverTheLimit() {
		browser.get(SESSION);
		String longPassword = "{\"email\":\"" + EMAIL + "\",\"password\":\"" + "x".repeat(70_000) + "\"}";
		String longDocument = "{" + " ".repeat(70_000) + "\"email\":\"" + EMAIL + "\",\"password\":\"wrong\"}";

		for (String json : List.of(longPassword, longDocument)) {
			var answer = browser.send("POST", SESSION, json);
			assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
			assertThat(answer.body()).containsEntry("detail", "Hay datos para corregir.").containsEntry("errors", List.of());
		}
	}

	@Test
	void opensOnlyTheSignIn() {
		browser.get(SESSION);

		for (String path : List.of("/api/v1/session/", "/api/v1/session/code/", "/api/v1/products", "/error")) {
			assertThat(browser.send("POST", path, "{}").error()).isEqualTo("401 SESSION_REQUIRED");
		}
		assertThat(browser.send("DELETE", SESSION, "").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.cookie("JSESSIONID")).isNull();
	}

	@Test
	void keepsCsrfWorkingFromTheSignInToTheNextOne() {
		String credentials = "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}";
		assertThat(browser.sendWithoutCsrf("POST", SESSION, credentials).error()).isEqualTo("403 INVALID_CSRF");
		String anonymousToken = browser.cookie("XSRF-TOKEN");

		assertThat(browser.send("POST", SESSION, credentials).status()).isEqualTo(200);
		String signedInToken = browser.cookie("XSRF-TOKEN");
		String oldSession = browser.cookie("JSESSIONID");
		assertThat(signedInToken).isNotNull().isNotEqualTo(anonymousToken);
		assertThat(browser.sendWithoutCsrf("DELETE", SESSION, "").error()).isEqualTo("403 INVALID_CSRF");

		assertThat(browser.send("DELETE", SESSION, "").status()).isEqualTo(204);
		assertThat(browser.cookie("XSRF-TOKEN")).isNotNull().isNotEqualTo(signedInToken);
		browser.setSession(oldSession);
		assertThat(browser.get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");

		assertThat(browser.send("POST", SESSION, credentials).status()).isEqualTo(200);
		assertThat(browser.send("DELETE", SESSION, "").status()).isEqualTo(204);
	}

	// The API takes only JSON. A broken form must not reach the log as our failure.
	@Test
	void rejectsABrokenFormWithoutLoggingAnError(CapturedOutput output) {
		String brokenForm = "multipart/form-data";
		browser.get(SESSION);

		var anonymous = browser.sendAs(brokenForm, "POST", SESSION, "bad");

		assertThat(anonymous.error()).isEqualTo("415 UNEXPECTED_ERROR");
		assertThat(anonymous.response().headers().firstValue("Content-Type")).hasValue("application/problem+json");
		assertThat(anonymous.body()).containsEntry("detail", "No pudimos completar la operación. Probá de nuevo.")
			.containsKey("traceId");
		browser.signIn(EMAIL, PASSWORD);
		assertThat(browser.sendAs(brokenForm, "GET", SESSION, "bad").status()).isEqualTo(200);
		assertThat(output).doesNotContain(" ERROR ");
	}

	@Test
	void answersADatabaseFailureAs500(CapturedOutput output) {
		jdbc.execute("ALTER TABLE app_user RENAME TO app_user_away");
		try {
			var answer = browser.signIn(EMAIL, PASSWORD);

			assertThat(answer.error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertThat(output).contains((String) answer.body().get("traceId"));
		}
		finally {
			jdbc.execute("ALTER TABLE app_user_away RENAME TO app_user");
		}
	}

	@Test
	void logsWhoSignedInWithoutPersonalData(CapturedOutput output) {
		browser.signIn(EMAIL, "wrong-password-1");
		browser.signIn("logged@prueba.example", PASSWORD);
		jdbc.update("UPDATE app_user SET email_confirmed_at = NULL WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
		jdbc.update("UPDATE app_user SET email_confirmed_at = now() WHERE id = ?", userId);
		suspendCompany();
		browser.signIn(EMAIL, PASSWORD);
		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL WHERE id = ?", companyId);
		browser.signIn(EMAIL, PASSWORD);

		assertThat(output)
			.contains("Password refused. userId=" + userId, "Sign in. userId=" + userId,
					"Sign in refused: email not confirmed. userId=" + userId,
					"Sign in refused: company suspended. userId=" + userId)
			.doesNotContain("Falta de pago", EMAIL, "logged@prueba.example", PASSWORD, "wrong-password-1", HASH,
					browser.cookie("JSESSIONID"), browser.cookie("XSRF-TOKEN"));
	}

	/** The body of a rejected sign in without its traceId, after checking that no session was left. */
	private Map<String, Object> rejected(String email, String password) {
		var body = new HashMap<>(browser.signIn(email, password).body());
		assertThat(body.remove("traceId")).isNotNull();
		assertThat(browser.cookie("JSESSIONID")).isNull();
		return body;
	}

}
