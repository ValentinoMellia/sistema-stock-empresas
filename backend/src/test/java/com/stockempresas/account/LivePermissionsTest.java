package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;

class LivePermissionsTest extends AbstractAccountTest {

	@Test
	void closesTheSessionOfADeactivatedUser() {
		browser.signIn(EMAIL, PASSWORD);

		jdbc.update("UPDATE app_user SET active = false WHERE id = ?", userId);
		assertThat(whoAmI()).isEqualTo("401 SESSION_REQUIRED");

		// The session is gone for good, not only paused.
		jdbc.update("UPDATE app_user SET active = true WHERE id = ?", userId);
		assertThat(whoAmI()).isEqualTo("401 SESSION_REQUIRED");
	}

	@Test
	void closesTheSessionWhenTheCompanyIsSuspended() {
		browser.signIn(EMAIL, PASSWORD);

		suspendCompany();
		assertThat(whoAmI()).isEqualTo("401 SESSION_REQUIRED");

		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL WHERE id = ?", companyId);
		assertThat(whoAmI()).isEqualTo("401 SESSION_REQUIRED");
	}

	@Test
	void appliesARoleChangeOnTheNextRequest() {
		changeRole("OPERATOR");
		browser.signIn(EMAIL, PASSWORD);
		assertThat(status("/test/supervisor")).isEqualTo(403);

		changeRole("SUPERVISOR");
		assertThat(status("/test/supervisor")).isEqualTo(200);
		assertThat(browser.get("/api/v1/session").body()).containsEntry("role", "SUPERVISOR");

		changeRole("OPERATOR");
		assertThat(browser.get("/test/supervisor").error()).isEqualTo("403 NOT_ALLOWED");
	}

	@Test
	void includesTheLowerRolesExceptForThePlatformAdministrator() {
		browser.signIn(EMAIL, PASSWORD);
		assertThat(status("/test/supervisor")).isEqualTo(200);
		assertThat(status("/test/operator")).isEqualTo(200);

		changeRole("SUPERVISOR");
		assertThat(status("/test/operator")).isEqualTo(200);

		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		browser.signIn("platform@prueba.example", PASSWORD);
		assertThat(status("/test/supervisor")).isEqualTo(403);
		assertThat(status("/test/operator")).isEqualTo(403);
	}

	@Test
	void answersAFailureWhileReadingTheUserAs500(CapturedOutput output) {
		browser.signIn(EMAIL, PASSWORD);
		jdbc.execute("ALTER TABLE app_user RENAME TO app_user_away");
		try {
			var answer = browser.get("/test/operator");

			assertThat(answer.error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertThat(output).contains("traceId=" + answer.body().get("traceId"));
		}
		finally {
			jdbc.execute("ALTER TABLE app_user_away RENAME TO app_user");
		}
	}

	private String whoAmI() {
		return browser.get("/api/v1/session").error();
	}

	private int status(String path) {
		return browser.get(path).status();
	}

	private void changeRole(String role) {
		jdbc.update("UPDATE app_user SET role = ? WHERE id = ?", role, userId);
	}

}
