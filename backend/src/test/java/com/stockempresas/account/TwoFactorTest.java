package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

class TwoFactorTest extends AbstractRegistrationTest {

	private static final String SESSION = "/api/v1/session";

	private static final String TWO_FACTOR = SESSION + "/two-factor";

	@Test
	void turnsTheCodeOnAndOffWithoutClosingTheOpenSessions() {
		var phone = new Browser(port);
		phone.signIn(EMAIL, PASSWORD);
		assertThat(browser.signIn(EMAIL, PASSWORD).body()).containsEntry("twoFactor", false);

		var answer = turnOn(browser);

		assertThat(answer.status()).isEqualTo(204);
		assertThat(answer.response().body()).isEmpty();
		assertThat(storedTwoFactor(EMAIL)).isTrue();
		assertThat(browser.get(SESSION).body()).containsEntry("twoFactor", true);
		assertThat(phone.get(SESSION).body()).containsEntry("twoFactor", true);
		assertThat(turnOff(phone, PASSWORD).status()).isEqualTo(204);
		assertThat(storedTwoFactor(EMAIL)).isFalse();
		assertThat(browser.get(SESSION).body()).containsEntry("twoFactor", false);
	}

	// Saving writes every column: a copy read before waiting would erase what AuthService counted meanwhile.
	@Test
	void turningItOnKeepsTheFailuresCountedMeanwhile() {
		browser.signIn(EMAIL, PASSWORD);

		var answers = overlapping("UPDATE app_user SET failed_attempts = 3 WHERE id = " + userId,
				() -> turnOn(browser));

		assertThat(answers.getFirst().status()).isEqualTo(204);
		assertThat(storedTwoFactor(EMAIL)).isTrue();
		assertThat(attempts()).containsEntry("failed_attempts", 3);
	}

	@Test
	void turningItOffAsksForThePasswordAndTurningItOnDoesNot() {
		browser.signIn(EMAIL, PASSWORD);
		// Ignored, whatever it is.
		for (String password : List.of("\"wrong\"", "123", "null")) {
			assertThat(browser.send("PUT", TWO_FACTOR, "{\"enabled\":true,\"password\":%s}".formatted(password)).status())
				.isEqualTo(204);
		}
		jdbc.update("UPDATE app_user SET failed_attempts = 2 WHERE id = ?", userId);

		for (String json : List.of("{\"enabled\":false}", "{\"enabled\":false,\"password\":null}",
				"{\"enabled\":false,\"password\":\" \"}", "{\"enabled\":false,\"password\":123}",
				"{\"enabled\":false,\"password\":[\"x\"]}")) {
			var answer = browser.send("PUT", TWO_FACTOR, json);
			assertThat(answer.error()).as(json).isEqualTo("400 VALIDATION_ERROR");
			assertThat(answer.response().body()).contains("\"field\":\"password\"");
		}
		assertThat(storedTwoFactor(EMAIL)).isTrue();

		assertThat(turnOff(browser, PASSWORD).status()).isEqualTo(204);
		assertThat(storedTwoFactor(EMAIL)).isFalse();
		assertThat(turnOff(browser, PASSWORD).status()).as("already off").isEqualTo(204);
		// Only finishing a sign in forgets them.
		assertThat(attempts()).containsEntry("failed_attempts", 2);
	}

	@Test
	void aWrongPasswordTurnsNothingOffAndKeepsTheSession() {
		browser.signIn(EMAIL, PASSWORD);
		turnOn(browser);

		var answer = turnOff(browser, "wrong");

		assertThat(answer.error()).isEqualTo("401 BAD_CREDENTIALS");
		assertThat(answer.body()).containsEntry("detail", "La contraseña no es correcta.");
		assertThat(storedTwoFactor(EMAIL)).isTrue();
		assertThat(attempts()).containsEntry("failed_attempts", 1);
		assertThat(browser.get(SESSION).body()).containsEntry("twoFactor", true);
	}

	@Test
	void theFailuresCountTogetherWithTheOnesOfTheSignIn(CapturedOutput output) {
		browser.signIn(EMAIL, PASSWORD);
		turnOn(browser);
		for (int failure = 1; failure <= 5; failure++) {
			var answer = failure % 2 == 0 ? new Browser(port).signIn(EMAIL, "wrong") : turnOff(browser, "wrong");
			assertThat(answer.error()).isEqualTo("401 BAD_CREDENTIALS");
			assertThat(attempts()).containsEntry("failed_attempts", failure);
		}
		clearInvocations(passwords);

		assertRefused(turnOff(browser, PASSWORD), 60);
		assertRefused(turnOff(browser, "wrong"), 60);
		assertRefused(new Browser(port).signIn(EMAIL, PASSWORD), 60);

		verify(passwords, never()).matches(any(), any());
		assertThat(attempts()).containsEntry("failed_attempts", 5);
		assertThat(storedTwoFactor(EMAIL)).isTrue();
		assertThat(output).doesNotContain(EMAIL, PASSWORD);
		clock.advance(Duration.ofMinutes(1));
		assertThat(turnOff(browser, PASSWORD).status()).isEqualTo(204);
		assertThat(attempts()).containsEntry("failed_attempts", 5);
	}

	@Test
	void turningItOffTwiceAtOnceWorks() {
		browser.signIn(EMAIL, PASSWORD);
		turnOn(browser);

		var answers = overlapping("SELECT id FROM app_user WHERE id = " + userId + " FOR UPDATE",
				() -> turnOff(browser, PASSWORD), () -> turnOff(browser, PASSWORD));

		assertThat(answers).extracting(Answer::status).containsOnly(204);
		assertThat(storedTwoFactor(EMAIL)).isFalse();
	}

	@Test
	void thePlatformAdministratorTurnsItOnAndOff() {
		String email = "platform@prueba.example";
		insertUser(null, email, "PLATFORM_ADMIN");
		browser.signIn(email, PASSWORD);

		assertThat(turnOn(browser).status()).isEqualTo(204);
		assertThat(storedTwoFactor(email)).isTrue();
		assertThat(turnOff(browser, "wrong").error()).isEqualTo("401 BAD_CREDENTIALS");
		assertThat(turnOff(browser, PASSWORD).status()).isEqualTo(204);
		assertThat(storedTwoFactor(email)).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"enabled\":null}", "{\"enabled\":\"yes\"}", "{\"enabled\":\"true\"}", "{\"enabled\":1}" })
	void asksForTrueOrFalse(String json) {
		browser.signIn(EMAIL, PASSWORD);

		var answer = browser.send("PUT", TWO_FACTOR, json);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.response().body()).contains("\"field\":\"enabled\"");
		assertThat(storedTwoFactor(EMAIL)).isFalse();
	}

	@Test
	void onlyWhoSignedInTurnsItOnAndWithTheCsrfToken() {
		assertThat(turnOn(browser).error()).isEqualTo("401 SESSION_REQUIRED");
		browser.signIn(EMAIL, PASSWORD);
		assertThat(browser.sendWithoutCsrf("PUT", TWO_FACTOR, "{\"enabled\":true}").error()).isEqualTo("403 INVALID_CSRF");
		assertThat(storedTwoFactor(EMAIL)).isFalse();
	}

	private static Answer turnOn(Browser who) {
		return who.send("PUT", TWO_FACTOR, "{\"enabled\":true}");
	}

	private static Answer turnOff(Browser who, String password) {
		return who.send("PUT", TWO_FACTOR, "{\"enabled\":false,\"password\":\"%s\"}".formatted(password));
	}

	private static void assertRefused(Answer answer, int seconds) {
		assertThat(answer.error()).isEqualTo("429 TOO_MANY_REQUESTS");
		assertThat(answer.response().headers().firstValue("Retry-After")).contains(String.valueOf(seconds));
	}

	private boolean storedTwoFactor(String email) {
		return jdbc.queryForObject("SELECT two_factor FROM app_user WHERE email = ?", Boolean.class, email);
	}

}
