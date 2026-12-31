package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

class TwoFactorTest extends AbstractRegistrationTest {

	private static final String SESSION = "/api/v1/session";

	private static final String CODE = SESSION + "/code";

	private static final String RESEND = CODE + "/resend";

	private static final String TWO_FACTOR = SESSION + "/two-factor";

	private static final String LEO = "leo@prueba.example";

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
		assertThat(answer.body()).containsEntry("detail", "El mail o la contraseña no son correctos.");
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
		assertThat(output).contains("Password refused. userId=" + userId, "Password refused while waiting. userId=" + userId)
			.doesNotContain(EMAIL, PASSWORD);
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

	@Test
	void signsInWithTheCodeUntilItIsTurnedOff() {
		browser.signIn(EMAIL, PASSWORD);
		turnOn(browser);
		browser.send("DELETE", SESSION, "");

		var first = browser.signIn(EMAIL, PASSWORD);

		assertThat(first.status()).isEqualTo(200);
		// Nothing else: whoever has only the password does not even learn the name.
		assertThat(first.body()).isEqualTo(Map.of("codeRequired", true));
		assertThat(lastMailTo(EMAIL)).startsWith("Tu código de verificación")
			// A code that nobody asked for means that someone else has the password.
			.contains("Si no lo pediste, no se lo pases a nadie.").doesNotContain("Lucía", "Distribuidora");
		var second = enter(browser, codeSentTo(EMAIL));
		assertThat(second.status()).isEqualTo(200);
		assertThat(second.body()).isEqualTo(Map.of("name", "Lucía Prueba", "role", "ADMIN", "company",
				"Distribuidora de prueba", "sellsToCompanies", true, "twoFactor", true));
		assertThat(browser.get(SESSION).body()).isEqualTo(second.body());

		turnOff(browser, PASSWORD);
		browser.send("DELETE", SESSION, "");
		assertThat(browser.signIn(EMAIL, PASSWORD).body()).containsEntry("name", "Lucía Prueba")
			.containsEntry("twoFactor", false).doesNotContainKey("codeRequired");
		assertThat(mailsTo(EMAIL)).hasSize(1);
	}

	@Test
	void thePasswordAloneOpensNothing() {
		askForCode(browser);

		assertThat(browser.get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.get("/api/v1/products").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.get("/api/v1/users").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(turnOff(browser, PASSWORD).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.send("DELETE", SESSION, "").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(storedTwoFactor(EMAIL)).isTrue();
	}

	@Test
	void theCodeNeedsThePasswordFirst() {
		String code = askForCode(browser);
		var stranger = new Browser(port);
		stranger.get(SESSION);

		assertThat(enter(stranger, code).error()).isEqualTo("401 INVALID_CODE");
		assertThat(resend(stranger).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(stranger.cookie("JSESSIONID")).isNull();
		assertThat(enter(browser, code).status()).isEqualTo(200);
	}

	@Test
	void theCodeWorksOnce() {
		var phone = new Browser(port);
		askForCode(phone);
		clock.advance(Duration.ofMinutes(1));
		String code = askForCode(browser);
		assertThat(enter(browser, code).status()).isEqualTo(200);

		// The phone still waits for a code, and this one was right.
		assertThat(enter(phone, code).error()).isEqualTo("401 INVALID_CODE");
		assertThat(enter(browser, code).error()).isEqualTo("401 INVALID_CODE");
		assertThat(phone.get(SESSION).status()).isEqualTo(401);
	}

	@Test
	void theCodeOfAnotherPersonDoesNotWork() {
		insertUser(companyId, LEO, "OPERATOR");
		jdbc.update("UPDATE app_user SET two_factor = true WHERE email = ?", LEO);
		String code = askForCode(browser);
		var other = new Browser(port);
		String codeOfLeo = askForCode(other, LEO);

		assertThat(enter(browser, codeOfLeo).error()).isEqualTo("401 INVALID_CODE");
		assertThat(enter(browser, code).status()).isEqualTo(200);
		assertThat(enter(other, codeOfLeo).body()).containsEntry("role", "OPERATOR");
	}

	// Pedro has both codes at once: one to confirm the email and one to sign in.
	@Test
	void eachCodeWorksOnlyForWhatItWasAskedFor() {
		register(CUIT, PEDRO, PASSWORD);
		String toConfirm = codeSentTo(PEDRO);
		jdbc.update("UPDATE app_user SET email_confirmed_at = now(), two_factor = true WHERE email = ?", PEDRO);
		String toSignIn = askForCode(browser, PEDRO);

		assertThat(enter(browser, toConfirm).error()).isEqualTo("401 INVALID_CODE");
		jdbc.update("UPDATE app_user SET email_confirmed_at = NULL, two_factor = false WHERE email = ?", PEDRO);
		assertThat(confirm(PEDRO, toSignIn, PASSWORD).error()).isEqualTo("401 INVALID_CODE");

		// And neither replaced the other.
		assertThat(confirm(PEDRO, toConfirm, PASSWORD).status()).isEqualTo(204);
		assertThat(enter(browser, toSignIn).status()).isEqualTo(200);
	}

	@ParameterizedTest
	@CsvSource({ "4, 200", "5, 401" })
	void acceptsFiveAttempts(int failures, int status) {
		String code = askForCode(browser);
		for (int failure = 1; failure <= failures; failure++) {
			assertThat(enter(browser, wrong(code)).error()).isEqualTo("401 INVALID_CODE");
		}

		assertThat(enter(browser, code).status()).isEqualTo(status);
		assertThat(browser.get(SESSION).status()).isEqualTo(status);
	}

	@ParameterizedTest
	@CsvSource({ "299, 200, 202", "300, 401, 401" })
	void waitsForTheCodeFiveMinutes(int seconds, int entering, int resending) {
		var phone = new Browser(port);
		insertUser(companyId, LEO, "OPERATOR");
		jdbc.update("UPDATE app_user SET two_factor = true WHERE email = ?", LEO);
		askForCode(phone, LEO);
		String code = askForCode(browser);
		clock.advance(Duration.ofSeconds(seconds));

		assertThat(resend(phone).status()).isEqualTo(resending);
		assertThat(enter(browser, code).status()).isEqualTo(entering);

		assertThat(browser.get(SESSION).status()).isEqualTo(entering);
		assertThat(mailsTo(LEO)).hasSize(resending == 202 ? 2 : 1);
	}

	@Test
	void aCodeSentAgainReplacesTheFirstOneAndHasItsOwnFiveMinutes() {
		String first = askForCode(browser);
		clock.advance(Duration.ofMinutes(4));

		var answer = resend(browser);

		assertThat(answer.status()).isEqualTo(202);
		assertThat(answer.response().body()).isEmpty();
		String second = codeSentTo(EMAIL);
		assertThat(enter(browser, first).error()).isEqualTo("401 INVALID_CODE");
		clock.advance(Duration.ofMinutes(4));
		assertThat(enter(browser, first).error()).isEqualTo("401 INVALID_CODE");
		assertThat(enter(browser, second).status()).isEqualTo(200);
	}

	@Test
	void aRefusedOrFailedResendGivesNoMoreTime() {
		askForCode(browser);
		assertRefused(resend(browser), 60);
		clock.advance(Duration.ofMinutes(4));
		withoutMail(() -> assertThat(resend(browser).error()).isEqualTo("503 MAIL_UNAVAILABLE"));
		assertRefused(resend(browser), 60);
		clock.advance(Duration.ofMinutes(1));

		assertThat(resend(browser).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(mailsTo(EMAIL)).hasSize(1);
	}

	// The new code is stored before sending it, as in the registration.
	@Test
	void whenTheMailServerConfirmsTooLateOnlyTheCodeThatArrivedWorks() {
		String first = askForCode(browser);
		clock.advance(Duration.ofMinutes(1));
		doAnswer(call -> {
			call.callRealMethod();
			throw new BusinessException(ErrorCode.MAIL_UNAVAILABLE);
		}).when(mailer).send(any(), any(), any());

		assertThat(resend(browser).error()).isEqualTo("503 MAIL_UNAVAILABLE");

		String second = codeSentTo(EMAIL);
		assertThat(enter(browser, first).error()).isEqualTo("401 INVALID_CODE");
		assertThat(enter(browser, second).status()).isEqualTo(200);
	}

	@Test
	void changesTheSessionIdAndTheCsrfTokenInBothSteps() {
		askForCode(browser);
		String waiting = browser.cookie("JSESSIONID");
		String waitingToken = browser.cookie("XSRF-TOKEN");
		clock.advance(Duration.ofMinutes(1));

		String code = askForCode(browser);
		String waitingAgain = browser.cookie("JSESSIONID");
		assertThat(waitingAgain).isNotNull().isNotEqualTo(waiting);
		assertThat(browser.cookie("XSRF-TOKEN")).isNotEqualTo(waitingToken);
		waitingToken = browser.cookie("XSRF-TOKEN");
		assertThat(enter(withSession(waiting), code).error()).isEqualTo("401 INVALID_CODE");
		assertThat(enter(browser, code).status()).isEqualTo(200);

		assertThat(browser.cookie("JSESSIONID")).isNotNull().isNotEqualTo(waitingAgain);
		assertThat(browser.cookie("XSRF-TOKEN")).isNotEqualTo(waitingToken);
		assertThat(withSession(waitingAgain).get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(resend(withSession(waitingAgain)).error()).isEqualTo("401 SESSION_REQUIRED");
		// Whoever is already in does not wait for a code any more.
		clock.advance(Duration.ofMinutes(1));
		assertThat(resend(browser).error()).isEqualTo("401 SESSION_REQUIRED");
	}

	@Test
	void startingWithACodeClosesTheSessionThatWasOpen() {
		insertUser(companyId, LEO, "OPERATOR");
		browser.signIn(LEO, PASSWORD);
		String open = browser.cookie("JSESSIONID");

		askForCode(browser);

		assertThat(browser.get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(withSession(open).get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
	}

	@Test
	void signingInWithoutACodeForgetsWhoWasWaiting() {
		insertUser(companyId, LEO, "OPERATOR");
		String code = askForCode(browser);

		assertThat(browser.signIn(LEO, PASSWORD).body()).containsEntry("role", "OPERATOR");

		assertThat(enter(browser, code).error()).isEqualTo("401 INVALID_CODE");
		assertThat(browser.get(SESSION).body()).containsEntry("role", "OPERATOR");
	}

	@Test
	void whoWasDeactivatedMeanwhileDoesNotSignIn() {
		String code = askForCode(browser);
		jdbc.update("UPDATE app_user SET active = false, failed_attempts = 2 WHERE id = ?", userId);
		clock.advance(Duration.ofMinutes(1));

		assertThat(resend(browser).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(enter(browser, code).error()).isEqualTo("401 INVALID_CODE");

		assertThat(browser.get(SESSION).status()).isEqualTo(401);
		assertThat(attempts()).containsEntry("failed_attempts", 2);
		assertThat(mailsTo(EMAIL)).hasSize(1);
	}

	@Test
	void aCompanySuspendedMeanwhileSaysWhyOnlyWithTheRightCode() {
		String code = askForCode(browser);
		suspendCompany();
		clock.advance(Duration.ofMinutes(1));

		assertThat(resend(browser).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(enter(browser, wrong(code)).error()).isEqualTo("401 INVALID_CODE");
		var answer = enter(browser, code);

		assertThat(answer.error()).isEqualTo("403 COMPANY_SUSPENDED");
		assertThat(answer.body()).containsEntry("data", Map.of("reason", "Falta de pago"));
		assertThat(browser.get(SESSION).status()).isEqualTo(401);
		assertThat(mailsTo(EMAIL)).hasSize(1);
	}

	@Test
	void aDeactivationThatIsBeingSavedAlsoStopsTheCode() {
		String code = askForCode(browser);

		var answers = overlapping("UPDATE app_user SET active = false WHERE id = " + userId, () -> enter(browser, code));

		assertThat(answers.getFirst().error()).isEqualTo("401 INVALID_CODE");
		assertThat(browser.get(SESSION).status()).isEqualTo(401);
	}

	@Test
	void aPasswordChangedMeanwhileStopsTheSignIn() {
		String code = askForCode(browser);
		changePassword();
		clock.advance(Duration.ofMinutes(1));

		assertThat(resend(browser).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(enter(browser, code).error()).isEqualTo("401 INVALID_CODE");

		assertThat(browser.get(SESSION).status()).isEqualTo(401);
		assertThat(mailsTo(EMAIL)).hasSize(1);
	}

	// Whoever knew the old password must not leave the owner without the new code.
	@Test
	void aSignInWithTheOldPasswordDoesNotSpendTheAttemptsOfTheNewOne() {
		var thief = new Browser(port);
		askForCode(thief);
		changePassword();
		clock.advance(Duration.ofMinutes(1));
		String code = askForCode(browser);

		for (int attempt = 1; attempt <= 5; attempt++) {
			assertThat(enter(thief, wrong(code)).error()).isEqualTo("401 INVALID_CODE");
		}

		assertThat(enter(browser, code).status()).isEqualTo(200);
	}

	@Test
	void aPasswordChangeThatIsBeingSavedAlsoStopsTheCode() {
		String code = askForCode(browser);

		var answers = overlapping("UPDATE app_user SET password_changed_at = now() WHERE id = " + userId,
				() -> enter(browser, code));

		assertThat(answers.getFirst().error()).isEqualTo("401 INVALID_CODE");
		assertThat(browser.get(SESSION).status()).isEqualTo(401);
	}

	@Test
	void withoutMailNobodySignsInAndNothingIsLeftHalfDone() {
		requireCode();
		withoutMail(() -> assertThat(browser.signIn(EMAIL, PASSWORD).error()).isEqualTo("503 MAIL_UNAVAILABLE"));

		assertThat(browser.cookie("JSESSIONID")).isNull();
		assertThat(browser.get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(resend(browser).error()).isEqualTo("401 SESSION_REQUIRED");
		// A failed mail also counts, as in the registration.
		assertRefused(browser.signIn(EMAIL, PASSWORD), 60);
		clock.advance(Duration.ofMinutes(1));
		assertThat(enter(browser, askForCode(browser)).status()).isEqualTo(200);
	}

	// Each code has five attempts: without this, writing the password again would give five more.
	@Test
	void thePasswordAndTheResendShareTheLimit() {
		String code = askForCode(browser);
		assertRefused(new Browser(port).signIn(EMAIL, PASSWORD), 60);
		assertRefused(browser.signIn(EMAIL, PASSWORD), 60);
		assertRefused(resend(browser), 60);
		assertThat(mailsTo(EMAIL)).hasSize(1);
		for (int minute = 1; minute < 5; minute++) {
			clock.advance(Duration.ofMinutes(1));
			assertThat((minute % 2 == 0 ? browser.signIn(EMAIL, PASSWORD) : resend(browser)).status()).isLessThan(300);
		}
		clock.advance(Duration.ofMinutes(1));

		assertRefused(browser.signIn(EMAIL, PASSWORD), 55 * 60);
		assertRefused(resend(browser), 55 * 60);

		assertThat(mailsTo(EMAIL)).hasSize(5);
		// A refusal changes nothing: the last code still works.
		assertThat(enter(browser, code).error()).isEqualTo("401 INVALID_CODE");
		assertThat(enter(browser, codeSentTo(EMAIL)).status()).isEqualTo(200);
	}

	@Test
	void nobodyWithoutThePasswordStopsTheSignIn() {
		assertThat(browser.signIn(EMAIL, "wrong").status()).isEqualTo(401);
		for (int minute = 0; minute < 5; minute++) {
			clock.advance(Duration.ofMinutes(1));
			assertThat(browser.send("POST", CONFIRMATIONS + "/resend", "{\"email\":\"%s\"}".formatted(EMAIL)).status())
				.isEqualTo(202);
		}

		assertThat(enter(browser, askForCode(browser)).status()).isEqualTo(200);
	}

	@Test
	void theFailuresAreForgottenOnlyWithTheRightCode() {
		for (int failure = 1; failure <= 4; failure++) {
			browser.signIn(EMAIL, "wrong");
		}
		String code = askForCode(browser);
		assertThat(attempts()).containsEntry("failed_attempts", 4);

		assertThat(new Browser(port).signIn(EMAIL, "wrong").error()).isEqualTo("401 BAD_CREDENTIALS");
		assertThat(attempts()).containsEntry("failed_attempts", 5);
		assertRefused(new Browser(port).signIn(EMAIL, PASSWORD), 60);

		assertThat(enter(browser, code).status()).isEqualTo(200);
		assertThat(attempts()).containsEntry("failed_attempts", 0).containsEntry("locked_until", null);
	}

	// The row is locked until the one that used the code waits for it. Either can be the refused one.
	@Test
	void onlyOneOfTwoSimultaneousRequestsUsesTheCode() {
		var phone = new Browser(port);
		askForCode(phone);
		clock.advance(Duration.ofMinutes(1));
		String code = askForCode(browser);
		var requests = new ArrayList<CompletableFuture<Answer>>();

		overlapping("SELECT id FROM app_user WHERE id = " + userId + " FOR UPDATE", () -> {
			requests.add(CompletableFuture.supplyAsync(() -> enter(browser, code)));
			requests.add(CompletableFuture.supplyAsync(() -> enter(phone, code)));
			return requests.getFirst().join();
		});

		var answers = requests.stream().map(CompletableFuture::join).toList();
		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(200, 401);
		assertThat(List.of(browser.get(SESSION).status(), phone.get(SESSION).status())).containsExactlyInAnyOrder(200, 401);
	}

	@Test
	void thePlatformAdministratorAlsoUsesACode() {
		String email = "platform@prueba.example";
		insertUser(null, email, "PLATFORM_ADMIN");
		browser.signIn(email, PASSWORD);
		assertThat(turnOn(browser).status()).isEqualTo(204);

		var answer = enter(browser, askForCode(browser, email));

		assertThat(answer.body()).containsEntry("role", "PLATFORM_ADMIN").containsEntry("company", null)
			.containsEntry("twoFactor", true);
	}

	@Test
	void aBadlyWrittenCodeSpendsNoAttempt() {
		String code = askForCode(browser);
		for (String wrong : List.of("{}", "{\"code\":null}", "{\"code\":\" \"}", "{\"code\":\"12345\"}",
				"{\"code\":\"12345a\"}", "{\"code\":\"1234567\"}")) {
			var answer = browser.send("POST", CODE, wrong);
			assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
			assertThat(answer.response().body()).contains("\"field\":\"code\"");
		}
		assertThat(browser.sendWithoutCsrf("POST", CODE, "{\"code\":\"%s\"}".formatted(code)).error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(browser.sendWithoutCsrf("POST", RESEND, "").error()).isEqualTo("403 INVALID_CSRF");

		assertThat(enter(browser, " " + code + " ").status()).isEqualTo(200);
	}

	@Test
	void neverShowsTheCodeOrTheEmail(CapturedOutput output) {
		requireCode();
		var answers = new ArrayList<Answer>();
		answers.add(browser.signIn(EMAIL, PASSWORD));
		String first = codeSentTo(EMAIL);
		clock.advance(Duration.ofMinutes(1));
		answers.add(resend(browser));
		String second = codeSentTo(EMAIL);
		answers.add(enter(browser, first));
		answers.add(enter(browser, second));
		clock.advance(Duration.ofMinutes(1));
		withoutMail(() -> answers.add(browser.signIn(EMAIL, PASSWORD)));

		assertThat(answers).extracting(Answer::status).containsExactly(200, 202, 401, 200, 503);
		String[] secrets = { first, second, EMAIL, PASSWORD };
		assertThat(output).contains("Sign in waits for the code. userId=" + userId, "Code sent again. userId=" + userId,
				"Sign in failed: wrong code. userId=" + userId, "Sign in. userId=" + userId).doesNotContain(secrets);
		assertThat(answers).allSatisfy(answer -> assertThat(answer.response().body()).doesNotContain(secrets));
	}

	private void requireCode() {
		jdbc.update("UPDATE app_user SET two_factor = true WHERE id = ?", userId);
	}

	private void changePassword() {
		jdbc.update("UPDATE app_user SET password_changed_at = now() WHERE id = ?", userId);
	}

	private String askForCode(Browser who) {
		requireCode();
		return askForCode(who, EMAIL);
	}

	/** The first step, for someone who has the code turned on. */
	private String askForCode(Browser who, String email) {
		assertThat(who.signIn(email, PASSWORD).body()).isEqualTo(Map.of("codeRequired", true));
		return codeSentTo(email);
	}

	private static Answer enter(Browser who, String code) {
		return who.send("POST", CODE, "{\"code\":\"%s\"}".formatted(code));
	}

	private static Answer resend(Browser who) {
		return who.send("POST", RESEND, "");
	}

	private void withoutMail(Runnable requests) {
		mailServerFails(100);
		try {
			requests.run();
		}
		finally {
			mailServerFails(0);
		}
	}

	/** Someone who knows the number of a session. */
	private Browser withSession(String id) {
		var thief = new Browser(port);
		thief.get(SESSION);
		thief.setSession(id);
		return thief;
	}

	/** Another code of six digits. */
	private static String wrong(String code) {
		return (code.startsWith("9") ? "0" : "9") + code.substring(1);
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
