package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

class PasswordResetTest extends AbstractRegistrationTest {

	private static final String RESETS = "/api/v1/password-resets";

	private static final String RESET_CONFIRMATIONS = RESETS + "/confirmations";

	private static final String SESSION = "/api/v1/session";

	private static final String NEW_PASSWORD = "another-password-2";

	private static final String NOBODY = "nadie@prueba.example";

	private static final String NOT_SENT = "Password reset: no mail, nobody can use it";

	private static final String NOTICE = "Cambió la contraseña de tu cuenta";

	@Autowired
	private ThreadPoolTaskExecutor background;

	@Test
	void choosesAnotherPasswordWithTheCodeOfTheMail() {
		var answer = ask(" LUCIA@prueba.example ");

		assertThat(answer.status()).isEqualTo(202);
		assertThat(answer.response().body()).isEmpty();
		waitForMails(EMAIL, 1);
		assertThat(lastMailTo(EMAIL)).startsWith("Elegí tu contraseña nueva")
			.contains("para elegir una contraseña nueva", "Vence en 5 minutos", "Si no lo pediste, no hagas nada")
			.doesNotContain("Lucía", "Distribuidora");

		var changed = change(EMAIL, codeSentTo(EMAIL), NEW_PASSWORD);

		assertThat(changed.status()).isEqualTo(204);
		assertThat(changed.response().body()).isEmpty();
		assertThat(passwords.matches(NEW_PASSWORD, storedHash())).isTrue();
		// It opens no session: the second step of the sign in cannot be avoided this way.
		assertThat(browser.get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.signIn(EMAIL, PASSWORD).error()).isEqualTo("401 BAD_CREDENTIALS");
		assertThat(browser.signIn(EMAIL, NEW_PASSWORD).status()).isEqualTo(200);
	}

	@Test
	void answersTheSameWhoeverHasTheEmail(CapturedOutput output) {
		Long suspended = insertCompany("Empresa suspendida", CUIT);
		insertUser(suspended, "suspendida@prueba.example", "ADMIN");
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", suspended);
		insertUser(companyId, "baja@prueba.example", "OPERATOR");
		jdbc.update("UPDATE app_user SET active = false WHERE email = 'baja@prueba.example'");
		insertUser(companyId, PEDRO, "OPERATOR");
		jdbc.update("UPDATE app_user SET email_confirmed_at = NULL WHERE email = ?", PEDRO);
		var withoutMail = List.of(NOBODY, "suspendida@prueba.example", "baja@prueba.example", PEDRO);
		var everyone = new ArrayList<>(withoutMail);
		everyone.add(EMAIL);

		assertThat(everyone).allSatisfy(email -> {
			var answer = ask(email);
			assertThat(answer.status()).isEqualTo(202);
			assertThat(answer.response().body()).isEmpty();
			assertRefused(ask(email), 60);
		});

		waitForMails(EMAIL, 1);
		await().atMost(Duration.ofSeconds(20)).until(() -> output.getOut().split(NOT_SENT, -1).length - 1 == 4);
		assertThat(withoutMail).allSatisfy(email -> assertThat(mailsTo(email)).isEmpty());
		String wrong = wrong(codeSentTo(EMAIL));
		assertThat(everyone).allSatisfy(email -> {
			clearInvocations(passwords);
			var answer = change(email, wrong, NEW_PASSWORD);
			assertThat(answer.error()).isEqualTo("401 INVALID_CODE");
			assertThat(answer.body()).containsEntry("detail", "No pudimos confirmarlo. Revisá los datos o pedí otro código.")
				.containsEntry("data", null);
			// The slow part is the same for all of them, so the delay tells nothing either.
			verify(passwords).encode(any());
		});
	}

	@Test
	void theAnswerDoesNotWaitForTheMail() throws InterruptedException {
		var sending = new CountDownLatch(1);
		var answered = new CountDownLatch(1);
		doAnswer(call -> {
			sending.countDown();
			assertThat(answered.await(20, TimeUnit.SECONDS)).isTrue();
			return call.callRealMethod();
		}).when(mailer).send(any(), any(), any());

		assertThat(ask(EMAIL).status()).isEqualTo(202);

		assertThat(sending.await(20, TimeUnit.SECONDS)).isTrue();
		assertThat(mailsTo(EMAIL)).isEmpty();
		answered.countDown();
		waitForMails(EMAIL, 1);
	}

	@Test
	void aFailedMailAnswersTheSameAndAnotherCodeCanBeAsked(CapturedOutput output) {
		mailServerFails(100);
		try {
			assertThat(ask(EMAIL).status()).isEqualTo(202);
			waitForLine(output, "Password reset: the mail was not sent. failure=BusinessException");
		}
		finally {
			mailServerFails(0);
		}
		assertThat(output).doesNotContain(EMAIL);
		assertRefused(ask(EMAIL), 60);
		clock.advance(Duration.ofMinutes(1));

		assertThat(change(EMAIL, askForCode(EMAIL), NEW_PASSWORD).status()).isEqualTo(204);
	}

	@Test
	void aFailureOfTheDatabaseAnswersTheSame(CapturedOutput output) {
		jdbc.execute("ALTER TABLE app_user RENAME TO app_user_away");
		try {
			assertThat(ask(EMAIL).status()).isEqualTo(202);
			waitForLine(output, "Password reset: the mail was not sent. failure=");
		}
		finally {
			jdbc.execute("ALTER TABLE app_user_away RENAME TO app_user");
		}
		assertThat(output).doesNotContain(EMAIL);
		assertThat(mailsTo(EMAIL)).isEmpty();
	}

	// The real one: without a maximum of threads it would grow instead of refusing.
	@Test
	void aFullQueueIsOnlyALineInTheLog(CapturedOutput output) {
		String code = askForCode(EMAIL);
		clock.advance(Duration.ofMinutes(1));
		var free = new CountDownLatch(1);
		try {
			// The mail arrives before its task ends, and a task that ends leaves a place.
			waitUntilNothingRuns();
			fillTheQueue(free);

			assertThat(ask(EMAIL).status()).isEqualTo(202);
			assertThat(output).contains("Password reset: the mail was not sent. failure=TaskRejectedException");
			assertThat(send(EMAIL, code, NEW_PASSWORD).status()).isEqualTo(204);
			assertThat(output).contains("Password reset: the notice was not sent. failure=TaskRejectedException")
				.doesNotContain(EMAIL);
		}
		finally {
			free.countDown();
			waitUntilNothingRuns();
		}
		assertThat(passwords.matches(NEW_PASSWORD, storedHash())).isTrue();
		assertThat(mailsTo(EMAIL)).hasSize(1);
	}

	@Test
	void tellsThePersonThatThePasswordChanged() {
		String code = askForCode(EMAIL);

		assertThat(send(EMAIL, code, NEW_PASSWORD).status()).isEqualTo(204);

		waitForMails(EMAIL, 2);
		assertThat(lastMailTo(EMAIL)).startsWith(NOTICE)
			.contains("Si fuiste vos, no hace falta que hagas nada", "Olvidé mi contraseña")
			.doesNotContain(code, NEW_PASSWORD, "Lucía", "Distribuidora");
	}

	@Test
	void theChangeDoesNotWaitForTheNotice() throws InterruptedException {
		String code = askForCode(EMAIL);
		var sending = new CountDownLatch(1);
		var answered = new CountDownLatch(1);
		doAnswer(call -> {
			sending.countDown();
			assertThat(answered.await(20, TimeUnit.SECONDS)).isTrue();
			return call.callRealMethod();
		}).when(mailer).send(any(), any(), any());

		assertThat(send(EMAIL, code, NEW_PASSWORD).status()).isEqualTo(204);

		assertThat(sending.await(20, TimeUnit.SECONDS)).isTrue();
		// Already stored: the notice never tells about a change that did not happen.
		assertThat(passwords.matches(NEW_PASSWORD, storedHash())).isTrue();
		answered.countDown();
		waitForMails(EMAIL, 2);
	}

	@Test
	void thePasswordChangesAlsoWithoutTheNotice(CapturedOutput output) {
		String code = askForCode(EMAIL);
		mailServerFails(100);
		try {
			assertThat(send(EMAIL, code, NEW_PASSWORD).status()).isEqualTo(204);
			waitForLine(output, "Password reset: the notice was not sent. failure=BusinessException");
		}
		finally {
			mailServerFails(0);
		}

		assertThat(output).doesNotContain(EMAIL, code, NEW_PASSWORD);
		assertThat(browser.signIn(EMAIL, NEW_PASSWORD).status()).isEqualTo(200);
	}

	// Whoever knew the old password could have used up the codes of the hour.
	@Test
	void theOwnerDoesNotWaitForTheSignInsWithTheOldPassword() {
		var thief = new Browser(port);
		for (int minute = 0; minute < 5; minute++) {
			startSignIn(thief, PASSWORD);
			clock.advance(Duration.ofMinutes(1));
		}
		assertThat(thief.signIn(EMAIL, PASSWORD).status()).isEqualTo(429);

		assertThat(change(EMAIL, askForCode(EMAIL), NEW_PASSWORD).status()).isEqualTo(204);

		assertThat(enter(browser, startSignIn(browser, NEW_PASSWORD)).status()).isEqualTo(200);
	}

	@ParameterizedTest
	@CsvSource({ "4, 204", "5, 401" })
	void acceptsFiveAttempts(int failures, int status) {
		String code = askForCode(EMAIL);
		for (int failure = 1; failure <= failures; failure++) {
			assertThat(change(EMAIL, wrong(code), NEW_PASSWORD).error()).isEqualTo("401 INVALID_CODE");
		}

		assertThat(change(EMAIL, code, NEW_PASSWORD).status()).isEqualTo(status);
		assertThat(storedHash().equals(HASH)).isEqualTo(status == 401);
	}

	@ParameterizedTest
	@CsvSource({ "299, 204", "300, 401" })
	void theCodeLastsFiveMinutes(int seconds, int status) {
		String code = askForCode(EMAIL);
		clock.advance(Duration.ofSeconds(seconds));

		assertThat(change(EMAIL, code, NEW_PASSWORD).status()).isEqualTo(status);
		assertThat(storedHash().equals(HASH)).isEqualTo(status == 401);
	}

	@Test
	void askingAgainReplacesTheCodeAndEachOneWorksOnce() {
		String first = askForCode(EMAIL);
		clock.advance(Duration.ofMinutes(1));
		String second = askForCode(EMAIL);

		assertThat(change(EMAIL, first, NEW_PASSWORD).error()).isEqualTo("401 INVALID_CODE");
		assertThat(storedHash()).isEqualTo(HASH);
		assertThat(change(EMAIL, second, NEW_PASSWORD).status()).isEqualTo(204);
		String changed = storedHash();
		assertThat(change(EMAIL, second, "third-password-3").error()).isEqualTo("401 INVALID_CODE");
		assertThat(storedHash()).isEqualTo(changed);
	}

	@Test
	void theCodeOfTheSignInAndThisOneAreNotTheSame() {
		String toSignIn = startSignIn(browser, PASSWORD);
		String toChange = askForCode(EMAIL);

		assertThat(change(EMAIL, toSignIn, NEW_PASSWORD).error()).isEqualTo("401 INVALID_CODE");
		assertThat(enter(browser, toChange).error()).isEqualTo("401 INVALID_CODE");

		// And neither replaced the other.
		assertThat(enter(browser, toSignIn).status()).isEqualTo(200);
		assertThat(change(EMAIL, toChange, NEW_PASSWORD).status()).isEqualTo(204);
	}

	@Test
	void hasItsOwnLimitOfMails() {
		for (int minute = 0; minute < 5; minute++) {
			assertThat(ask(EMAIL).status()).isEqualTo(202);
			clock.advance(Duration.ofMinutes(1));
		}
		assertRefused(ask(EMAIL), 55 * 60);
		for (int minute = 0; minute < 5; minute++) {
			assertThat(resendConfirmation(EMAIL).status()).isEqualTo(202);
			clock.advance(Duration.ofMinutes(1));
		}
		assertThat(resendConfirmation(EMAIL).status()).isEqualTo(429);

		waitForMails(EMAIL, 5);
		assertThat(resendConfirmation(NOBODY).status()).isEqualTo(202);
		assertThat(ask(NOBODY).status()).isEqualTo(202);
	}

	@Test
	void aWrongRequestDoesNotSpendTheCode() {
		String code = askForCode(EMAIL);
		// 37 letters of two bytes: BCrypt would ignore the end.
		for (String password : List.of("", " ", "eleven-char", "ñ".repeat(37))) {
			var answer = change(EMAIL, code, password);
			assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
			assertThat(answer.response().body()).contains("\"field\":\"password\"");
		}
		for (String wrong : List.of("", "12345", "12345a", "1234567")) {
			var answer = change(EMAIL, wrong, NEW_PASSWORD);
			assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
			assertThat(answer.response().body()).contains("\"field\":\"code\"");
		}
		for (String wrong : List.of("", "pedro", "peña@prueba.example")) {
			for (var answer : List.of(ask(wrong), change(wrong, code, NEW_PASSWORD))) {
				assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
				assertThat(answer.response().body()).contains("\"field\":\"email\"");
			}
		}
		assertThat(storedHash()).isEqualTo(HASH);

		assertThat(change(EMAIL, " " + code + " ", NEW_PASSWORD).status()).isEqualTo(204);
	}

	// The clock of Java can have more digits than the column: the new session must not look like an old one.
	@Test
	void closesEverySessionAndTheNewOneStays() {
		var phone = new Browser(port);
		browser.signIn(EMAIL, PASSWORD);
		phone.signIn(EMAIL, PASSWORD);
		clock.advance(Duration.ofNanos(123_456_789));
		try {
			assertThat(change(EMAIL, askForCode(EMAIL), NEW_PASSWORD).status()).isEqualTo(204);
			assertThat(jdbc.queryForObject("SELECT password_changed_at FROM app_user WHERE id = ?", Timestamp.class,
					userId).toInstant()).isEqualTo(clock.instant().minusNanos(789));
		}
		finally {
			clock.advance(Duration.ofNanos(1_000_000_000 - 123_456_789));
		}

		assertThat(browser.get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(phone.get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.signIn(EMAIL, NEW_PASSWORD).status()).isEqualTo(200);
		assertThat(browser.get(SESSION).status()).isEqualTo(200);
	}

	@Test
	void stopsTheSignInsThatWaitForACodeAndStillAsksForIt() {
		var thief = new Browser(port);
		String old = startSignIn(thief, PASSWORD);

		assertThat(change(EMAIL, askForCode(EMAIL), NEW_PASSWORD).status()).isEqualTo(204);

		assertThat(enter(thief, old).error()).isEqualTo("401 INVALID_CODE");
		assertThat(thief.get(SESSION).status()).isEqualTo(401);
		clock.advance(Duration.ofMinutes(1));
		assertThat(enter(browser, startSignIn(browser, NEW_PASSWORD)).status()).isEqualTo(200);
	}

	@Test
	void forgetsTheFailedAttempts() {
		for (int failure = 1; failure <= 5; failure++) {
			browser.signIn(EMAIL, "wrong");
		}
		assertRefused(browser.signIn(EMAIL, PASSWORD), 60);

		assertThat(change(EMAIL, askForCode(EMAIL), NEW_PASSWORD).status()).isEqualTo(204);

		assertThat(attempts()).containsEntry("failed_attempts", 0).containsEntry("locked_until", null);
		assertThat(browser.signIn(EMAIL, NEW_PASSWORD).status()).isEqualTo(200);
	}

	// The row is locked until the one that used the code waits for it. Either can be the refused one.
	@Test
	void onlyOneOfTwoSimultaneousChangesUsesTheCode() {
		String code = askForCode(EMAIL);
		var requests = new ArrayList<CompletableFuture<Answer>>();
		var candidates = List.of(NEW_PASSWORD, "third-password-3");

		overlapping("SELECT id FROM app_user WHERE id = " + userId + " FOR UPDATE", () -> {
			candidates.forEach(
					password -> requests.add(CompletableFuture.supplyAsync(() -> change(EMAIL, code, password))));
			return requests.getFirst().join();
		});

		var answers = requests.stream().map(CompletableFuture::join).toList();
		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 401);
		String winner = candidates.get(answers.getFirst().status() == 204 ? 0 : 1);
		assertThat(passwords.matches(winner, storedHash())).isTrue();
		waitForMails(EMAIL, 2);
	}

	@Test
	void whoIsDeactivatedMeanwhileKeepsTheOldPassword() {
		String code = askForCode(EMAIL);

		var answers = overlapping("UPDATE app_user SET active = false WHERE id = " + userId,
				() -> change(EMAIL, code, NEW_PASSWORD));

		assertThat(answers.getFirst().error()).isEqualTo("401 INVALID_CODE");
		assertThat(storedHash()).isEqualTo(HASH);
	}

	@Test
	void thePlatformAdministratorCanToo() {
		String email = "platform@prueba.example";
		insertUser(null, email, "PLATFORM_ADMIN");

		assertThat(change(email, askForCode(email), NEW_PASSWORD).status()).isEqualTo(204);

		assertThat(browser.signIn(email, NEW_PASSWORD).body()).containsEntry("role", "PLATFORM_ADMIN");
	}

	@Test
	void asksForTheCsrfToken() {
		String code = askForCode(EMAIL);
		clock.advance(Duration.ofMinutes(1));

		assertThat(browser.sendWithoutCsrf("POST", RESETS, "{\"email\":\"%s\"}".formatted(EMAIL)).error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(browser.sendWithoutCsrf("POST", RESET_CONFIRMATIONS, confirmation(EMAIL, code, NEW_PASSWORD)).error())
			.isEqualTo("403 INVALID_CSRF");

		assertThat(storedHash()).isEqualTo(HASH);
		// The first one did not replace the code, and the second one did not spend it.
		assertThat(change(EMAIL, code, NEW_PASSWORD).status()).isEqualTo(204);
	}

	@Test
	void neverShowsTheCodeTheEmailOrThePassword(CapturedOutput output) {
		String code = askForCode(EMAIL);
		waitForLine(output, "Password reset: code sent. userId=" + userId);
		ask(NOBODY);
		waitForLine(output, NOT_SENT);

		var answers = List.of(change(EMAIL, wrong(code), NEW_PASSWORD), change(EMAIL, code, NEW_PASSWORD), ask(EMAIL));

		assertThat(answers).extracting(Answer::status).containsExactly(401, 204, 429);
		String[] secrets = { code, EMAIL, NOBODY, NEW_PASSWORD, storedHash() };
		assertThat(output).contains("Password reset refused", "Password changed. userId=" + userId).doesNotContain(secrets);
		assertThat(answers).allSatisfy(answer -> assertThat(answer.response().body()).doesNotContain(secrets));
	}

	private Answer ask(String email) {
		return browser.send("POST", RESETS, "{\"email\":\"%s\"}".formatted(email));
	}

	/** Waits for the notice too, so that it does not arrive in the middle of what comes next. */
	private Answer change(String email, String code, String password) {
		var answer = send(email, code, password);
		if (answer.status() == 204) {
			await().atMost(Duration.ofSeconds(20))
				.untilAsserted(() -> assertThat(mailsTo(email)).anyMatch(mail -> NOTICE.equals(mail.get("Subject"))));
		}
		return answer;
	}

	private Answer send(String email, String code, String password) {
		return browser.send("POST", RESET_CONFIRMATIONS, confirmation(email, code, password));
	}

	private Answer resendConfirmation(String email) {
		return browser.send("POST", CONFIRMATIONS + "/resend", "{\"email\":\"%s\"}".formatted(email));
	}

	/** The mail leaves after the answer. */
	private String askForCode(String email) {
		int before = mailsTo(email).size();
		assertThat(ask(email).status()).isEqualTo(202);
		waitForMails(email, before + 1);
		return codeSentTo(email);
	}

	private void waitUntilNothingRuns() {
		await().atMost(Duration.ofSeconds(20)).until(() -> background.getActiveCount() == 0);
	}

	/** The threads first: one that is free would take a task of the queue, and leave a place in it. */
	private void fillTheQueue(CountDownLatch free) {
		Runnable busy = () -> {
			try {
				free.await();
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		};
		int threads = background.getCorePoolSize();
		for (int task = 0; task < threads; task++) {
			background.execute(busy);
		}
		await().atMost(Duration.ofSeconds(20)).until(() -> background.getActiveCount() == threads);
		try {
			for (int task = 0; task < 200; task++) {
				background.execute(busy);
			}
		}
		catch (TaskRejectedException ex) {
			// Full.
		}
	}

	private void waitForMails(String email, int mails) {
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(mailsTo(email)).hasSize(mails));
	}

	private static void waitForLine(CapturedOutput output, String line) {
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(output).contains(line));
	}

	/** The first step, with two factor on. */
	private String startSignIn(Browser who, String password) {
		jdbc.update("UPDATE app_user SET two_factor = true WHERE id = ?", userId);
		assertThat(who.signIn(EMAIL, password).body()).isEqualTo(Map.of("codeRequired", true));
		return codeSentTo(EMAIL);
	}

	private static Answer enter(Browser who, String code) {
		return who.send("POST", SESSION + "/code", "{\"code\":\"%s\"}".formatted(code));
	}

	private String storedHash() {
		return jdbc.queryForObject("SELECT password_hash FROM app_user WHERE id = ?", String.class, userId);
	}

	/** Another code of six digits. */
	private static String wrong(String code) {
		return (code.startsWith("9") ? "0" : "9") + code.substring(1);
	}

	private static void assertRefused(Answer answer, int seconds) {
		assertThat(answer.error()).isEqualTo("429 TOO_MANY_REQUESTS");
		assertThat(answer.response().headers().firstValue("Retry-After")).contains(String.valueOf(seconds));
	}

}
