package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;

import com.stockempresas.Browser;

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
	void closesEverySessionOpenedBeforeAPasswordChange() {
		var phone = new Browser(port);
		browser.signIn(EMAIL, PASSWORD);
		phone.signIn(EMAIL, PASSWORD);

		changePasswordAt("2026-12-30 10:00:00.123456Z");
		assertThat(whoAmI()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(phone.get("/api/v1/session").error()).isEqualTo("401 SESSION_REQUIRED");

		// One opened afterwards stays, until the next change.
		browser.signIn(EMAIL, PASSWORD);
		assertThat(status("/api/v1/session")).isEqualTo(200);
		changePasswordAt("2026-12-30 10:00:00.123457Z");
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

	private void changePasswordAt(String time) {
		jdbc.update("UPDATE app_user SET password_changed_at = ?::timestamptz WHERE id = ?", time, userId);
	}

	private void changeRole(String role) {
		jdbc.update("UPDATE app_user SET role = ? WHERE id = ?", role, userId);
	}

}
