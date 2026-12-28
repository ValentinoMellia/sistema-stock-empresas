package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.boot.test.system.CapturedOutput;

import com.stockempresas.Browser.Answer;
import com.stockempresas.shared.TooManyRequestsException;

class RegistrationResendTest extends AbstractRegistrationTest {

	private static final String RESEND = CONFIRMATIONS + "/resend";

	private static final String ANA = "ana@prueba.example";

	@Test
	void sendsAnotherCodeAndThePreviousOneIsUseless() {
		register(CUIT, PEDRO, PASSWORD);
		String oldCode = codeSentTo(PEDRO);
		clock.advance(Duration.ofMinutes(1));

		var answer = resend(" PEDRO@prueba.example ");

		assertThat(answer.status()).isEqualTo(202);
		assertThat(answer.response().body()).isEmpty();
		assertThat(mailsTo(PEDRO)).hasSize(2);
		assertThat(lastMailTo(PEDRO)).startsWith("Tu código de verificación").doesNotContain("Pinos", "Pedro", CUIT);
		assertThat(confirm(PEDRO, oldCode, PASSWORD).error()).isEqualTo("401 INVALID_CODE");
		assertThat(confirm(PEDRO, codeSentTo(PEDRO), PASSWORD).status()).isEqualTo(204);
	}

	// Registering and resending share the limit: each one gives a code with new attempts.
	@Test
	void waitsAMinuteBetweenRequestsAndARefusedOneChangesNothing() {
		register(CUIT, PEDRO, PASSWORD);
		String code = codeSentTo(PEDRO);
		var before = registered();
		Mockito.clearInvocations(passwords);

		assertRefused(resend(PEDRO), 60);
		clock.advance(Duration.ofSeconds(59));
		assertRefused(resend(PEDRO), 1);
		assertRefused(register(OTHER_CUIT, PEDRO, "second-password"), 1);

		verify(passwords, never()).encode(any());
		assertThat(registered()).isEqualTo(before);
		assertThat(mailsTo(PEDRO)).hasSize(1);
		assertThat(confirm(PEDRO, code, PASSWORD).status()).isEqualTo(204);
		clock.advance(Duration.ofSeconds(1));
		assertThat(resend(PEDRO).status()).isEqualTo(202);
	}

	@Test
	void refusesTheSixthRequestInAnHour() {
		for (int minute = 0; minute < 5; minute++) {
			var answer = minute % 2 == 0 ? register(CUIT, PEDRO, PASSWORD) : resend(PEDRO);
			assertThat(answer.status()).isEqualTo(202);
			clock.advance(Duration.ofMinutes(1));
		}

		assertRefused(resend(PEDRO), 55 * 60);
		assertRefused(register(CUIT, PEDRO, PASSWORD), 55 * 60);
		assertThat(resend(ANA).status()).isEqualTo(202);
		clock.advance(Duration.ofMinutes(55).minusSeconds(1));
		assertRefused(resend(PEDRO), 1);
		// Only the first place is free again.
		clock.advance(Duration.ofSeconds(1));
		assertThat(resend(PEDRO).status()).isEqualTo(202);
		assertRefused(resend(PEDRO), 60);
	}

	// Pedro is suspended and Ana does not exist. The last one is the account that does get codes.
	@ParameterizedTest
	@ValueSource(strings = { EMAIL, PEDRO, ANA, "waiting@prueba.example" })
	void answersAndLimitsEveryEmailTheSame(String email) {
		register(CUIT, PEDRO, PASSWORD);
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE cuit = ?", CUIT);
		register(OTHER_CUIT, "waiting@prueba.example", PASSWORD);
		clock.advance(Duration.ofHours(1));
		int mailsBefore = mailsTo(email).size();

		var answers = new ArrayList<Answer>();
		for (int minute = 0; minute < 5; minute++) {
			answers.add(resend(email));
			answers.add(resend(email));
			clock.advance(Duration.ofMinutes(1));
		}
		answers.add(resend(email));

		assertThat(answers).extracting(Answer::status)
			.containsExactly(202, 429, 202, 429, 202, 429, 202, 429, 202, 429, 429);
		assertThat(answers).filteredOn(answer -> answer.status() == 202)
			.allSatisfy(answer -> assertThat(answer.response().body()).isEmpty());
		assertRefused(answers.get(1), 60);
		assertRefused(answers.getLast(), 55 * 60);
		assertThat(mailsTo(email)).hasSize(mailsBefore + (email.startsWith("waiting") ? 5 : 0));
	}

	@Test
	void aUsedCuitGivesItsPlaceBack() {
		insertCompany("Otra empresa", CUIT);

		for (int typo = 0; typo < 6; typo++) {
			assertThat(register(CUIT, PEDRO, PASSWORD).error()).isEqualTo("409 CUIT_TAKEN");
		}

		assertThat(register(OTHER_CUIT, PEDRO, PASSWORD).status()).isEqualTo(202);
		assertRefused(register(CUIT, PEDRO, PASSWORD), 60);
	}

	@Test
	void aFailedMailCountsAndAWrongRequestDoesNot() {
		assertThat(register(CUIT, PEDRO, "eleven-char").status()).isEqualTo(400);
		mailServerFails(100);
		try {
			assertThat(register(CUIT, PEDRO, PASSWORD).error()).isEqualTo("503 MAIL_UNAVAILABLE");
			assertRefused(resend(PEDRO), 60);
			clock.advance(Duration.ofMinutes(1));
			assertThat(resend(PEDRO).error()).isEqualTo("503 MAIL_UNAVAILABLE");
		}
		finally {
			mailServerFails(0);
		}
		assertRefused(resend(PEDRO), 60);
		clock.advance(Duration.ofMinutes(1));

		assertThat(resend(PEDRO).status()).isEqualTo(202);

		assertThat(confirm(PEDRO, codeSentTo(PEDRO), PASSWORD).status()).isEqualTo(204);
	}

	// The table is locked until one of them has passed the limit and waits for it. Either can be the refused one.
	@Test
	void onlyOneOfASimultaneousRegistrationAndResendPasses() {
		var requests = new ArrayList<CompletableFuture<Answer>>();

		overlapping("LOCK TABLE app_user", () -> {
			requests.add(CompletableFuture.supplyAsync(() -> register(CUIT, PEDRO, PASSWORD)));
			requests.add(CompletableFuture.supplyAsync(() -> resend(PEDRO)));
			return requests.getFirst().join();
		});

		var answers = requests.stream().map(CompletableFuture::join).toList();
		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(202, 429);
		assertThat(answers).filteredOn(answer -> answer.status() == 429).allSatisfy(answer -> assertRefused(answer, 60));
	}

	// The limit asks for the time once it is inside: the two would meet there if the second one could come in.
	@Test
	void checksAndCountsInOneStep() {
		var bothReady = new CyclicBarrier(2);
		var bothInside = new CyclicBarrier(2);
		var met = new AtomicBoolean();
		var limit = new MailRequestLimit(new MovableClock() {
			@Override
			public Instant instant() {
				try {
					bothInside.await(2, TimeUnit.SECONDS);
					met.set(true);
				}
				catch (TimeoutException | BrokenBarrierException | InterruptedException ex) {
					// Nobody else could come in.
				}
				return super.instant();
			}
		});
		Supplier<Boolean> passes = () -> {
			try {
				bothReady.await(20, TimeUnit.SECONDS);
				limit.take(PEDRO);
				return true;
			}
			catch (TooManyRequestsException ex) {
				return false;
			}
			catch (TimeoutException | BrokenBarrierException | InterruptedException ex) {
				throw new IllegalStateException(ex);
			}
		};

		var passed = Stream.of(passes, passes).map(CompletableFuture::supplyAsync).toList().stream()
			.map(CompletableFuture::join).toList();

		assertThat(met).as("both were inside at once").isFalse();
		assertThat(passed).containsExactlyInAnyOrder(true, false);
	}

	@Test
	void forgetsTheEmailsThatDoNotComeBack() {
		var time = new MovableClock();
		var limit = new MailRequestLimit(time);
		limit.take(PEDRO);
		time.advance(Duration.ofHours(1));

		limit.take(ANA);

		assertThat(limit).extracting("requests", MAP).containsOnlyKeys(ANA);
	}

	// Going through every email on each request would make everybody wait for the lock.
	@Test
	void cleansTheAskedEmailAndTheOthersOnlyOnceAMinute() {
		var time = new MovableClock();
		var limit = new MailRequestLimit(time);
		limit.take(PEDRO);
		limit.take(ANA);
		time.advance(Duration.ofMinutes(60).minusSeconds(30));
		limit.take("eva@prueba.example");
		time.advance(Duration.ofSeconds(30));

		limit.take(PEDRO);

		assertThat(limit).extracting("requests", MAP).as("the last cleaning was 30 seconds ago")
			.containsOnlyKeys(PEDRO, ANA, "eva@prueba.example")
			.hasEntrySatisfying(PEDRO, previous -> assertThat((Collection<?>) previous).hasSize(1));
		time.advance(Duration.ofSeconds(30));
		limit.take("leo@prueba.example");
		assertThat(limit).extracting("requests", MAP)
			.containsOnlyKeys(PEDRO, "eva@prueba.example", "leo@prueba.example");
	}

	@Test
	void resendingAsksForTheCsrfTokenAndAValidEmail() {
		assertThat(browser.sendWithoutCsrf("POST", RESEND, "{\"email\":\"pedro@prueba.example\"}").error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(browser.get(RESEND).error()).isEqualTo("401 SESSION_REQUIRED");
		for (String wrong : List.of("", "pedro", "peña@prueba.example", "pedro@prueba.example,ana@prueba.example")) {
			var answer = resend(wrong);
			assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
			assertThat(answer.response().body()).contains("\"field\":\"email\"");
		}
	}

	@Test
	void resendingNeverShowsTheCodeOrTheEmail(CapturedOutput output) {
		register(CUIT, PEDRO, PASSWORD);
		clock.advance(Duration.ofMinutes(1));

		var answers = List.of(resend(PEDRO), resend(PEDRO), resend(ANA));

		assertThat(answers).extracting(Answer::status).containsExactly(202, 429, 202);
		String[] secrets = { codeSentTo(PEDRO), PEDRO, ANA };
		assertThat(output).contains("Code sent again. userId=").doesNotContain(secrets);
		assertThat(answers).allSatisfy(answer -> assertThat(answer.response().body()).doesNotContain(secrets));
	}

	@Test
	void anUnconfirmedAccountFreesItsCuitAfterADayAndNotBefore() {
		register(CUIT, PEDRO, PASSWORD);
		clock.advance(Duration.ofHours(24).minusSeconds(1));
		assertThat(register(CUIT, ANA, PASSWORD).error()).isEqualTo("409 CUIT_TAKEN");
		assertThat(registered()).hasSize(1).first().asString().contains(PEDRO);
		clock.advance(Duration.ofSeconds(1));

		assertThat(register(CUIT, ANA, PASSWORD).status()).isEqualTo(202);

		assertThat(registered()).hasSize(1).first().asString().contains(CUIT, ANA);
		assertThat(count("company")).isEqualTo(2);
		assertThat(browser.signIn(PEDRO, PASSWORD).error()).isEqualTo("401 BAD_CREDENTIALS");
		assertThat(confirm(ANA, codeSentTo(ANA), PASSWORD).status()).isEqualTo(204);
		// The new account has its own day.
		assertThat(register(CUIT, "eva@prueba.example", PASSWORD).error()).isEqualTo("409 CUIT_TAKEN");
	}

	@ParameterizedTest
	@ValueSource(strings = { "UPDATE app_user SET email_confirmed_at = now()",
			"UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago'",
			// Somebody else of the company confirmed.
			"INSERT INTO app_user (company_id, name, email, phone, password_hash, role, email_confirmed_at) "
					+ "SELECT id, 'Eva', 'eva@prueba.example', '3510000000', 'x', 'ADMIN', now() FROM company" })
	void neverFreesTheCuitOfAConfirmedOrSuspendedAccount(String change) {
		jdbc.update("DELETE FROM app_user");
		jdbc.update("DELETE FROM company");
		register(CUIT, PEDRO, PASSWORD);
		jdbc.update(change);
		var before = registered();
		clock.advance(Duration.ofDays(365));

		assertThat(register(CUIT, ANA, PASSWORD).error()).isEqualTo("409 CUIT_TAKEN");

		assertThat(registered()).isEqualTo(before);
	}

	// Nothing is stored, so nothing is deleted either.
	@Test
	void aConfirmedEmailDoesNotFreeAnExpiredCuit() {
		register(CUIT, PEDRO, PASSWORD);
		clock.advance(Duration.ofHours(24));

		assertThat(register(CUIT, EMAIL, PASSWORD).status()).isEqualTo(202);

		assertThat(registered()).hasSize(1).first().asString().contains(PEDRO);
		assertThat(lastMailTo(EMAIL)).startsWith("Ya tenés una cuenta");
	}

	@Test
	void anUnconfirmedAccountCanMoveToAnExpiredCuit() {
		register(CUIT, PEDRO, PASSWORD);
		clock.advance(Duration.ofHours(24));
		register(OTHER_CUIT, ANA, PASSWORD);
		clock.advance(Duration.ofMinutes(1));

		assertThat(register(CUIT, ANA, PASSWORD).status()).isEqualTo(202);

		assertThat(registered()).hasSize(1).first().asString().contains(CUIT, ANA);
		assertThat(count("company")).isEqualTo(2);
	}

	@Test
	void keepsTheOwnerWhoConfirmsWhileSomeoneWaitsForTheCuit() {
		register(CUIT, PEDRO, PASSWORD);
		clock.advance(Duration.ofHours(24));

		var answers = overlapping("UPDATE app_user SET email_confirmed_at = now() WHERE email = '" + PEDRO + "'",
				() -> register(CUIT, ANA, PASSWORD));

		assertThat(answers.getFirst().error()).isEqualTo("409 CUIT_TAKEN");
		assertThat(registered()).hasSize(1).first().asString().contains(PEDRO).endsWith("|confirmed");
	}

	// Both wait for the same row, so either can win.
	@Test
	void theOwnerConfirmsOrSomeoneElseGetsTheCuitButNeverBoth() {
		register(CUIT, PEDRO, PASSWORD);
		clock.advance(Duration.ofHours(24));
		resend(PEDRO);
		String code = codeSentTo(PEDRO);

		var answers = overlapping("SELECT id FROM app_user FOR UPDATE", () -> confirm(PEDRO, code, PASSWORD),
				() -> register(CUIT, ANA, PASSWORD));

		boolean confirmed = answers.getFirst().status() == 204;
		assertThat(answers).extracting(Answer::status)
			.containsExactlyElementsOf(confirmed ? List.of(204, 409) : List.of(401, 202));
		assertThat(registered()).hasSize(1).first().asString().contains(confirmed ? PEDRO : ANA)
			.endsWith(confirmed ? "|confirmed" : "|unconfirmed");
		assertThat(count("company")).isEqualTo(2);
	}

	@Test
	void onlyOneOfTwoSimultaneousClaimsGetsAnExpiredCuit() {
		register(CUIT, PEDRO, PASSWORD);
		clock.advance(Duration.ofHours(24));

		var answers = overlapping("SELECT id FROM app_user FOR UPDATE", () -> register(CUIT, ANA, PASSWORD),
				() -> register(CUIT, "eva@prueba.example", PASSWORD));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(202, 409);
		assertThat(registered()).hasSize(1).noneMatch(row -> row.contains(PEDRO));
		assertThat(count("company")).isEqualTo(2);
	}

	// Each one needs the row of the other. If each one locked its own first, PostgreSQL would cancel one.
	@Test
	void twoExpiredAccountsCanSwapTheirCuits() {
		register(CUIT, PEDRO, PASSWORD);
		register(OTHER_CUIT, ANA, PASSWORD);
		clock.advance(Duration.ofHours(24));

		var answers = overlapping("SELECT id FROM app_user FOR UPDATE", () -> register(OTHER_CUIT, PEDRO, PASSWORD),
				() -> register(CUIT, ANA, PASSWORD));

		assertThat(answers).extracting(Answer::status).containsOnly(202);
		assertThat(registered()).hasSize(2)
			.allMatch(row -> row.contains(PEDRO) ? row.contains(OTHER_CUIT) : row.contains(CUIT));
	}

	private Answer resend(String email) {
		return browser.send("POST", RESEND, "{\"email\":\"%s\"}".formatted(email));
	}

	/** The whole answer: it must not depend on the account. */
	private static void assertRefused(Answer answer, int seconds) {
		assertThat(answer.error()).isEqualTo("429 TOO_MANY_REQUESTS");
		assertThat(answer.response().headers().firstValue("Retry-After")).contains(String.valueOf(seconds));
		var body = new HashMap<>(answer.body());
		assertThat(body.remove("traceId")).isNotNull();
		assertThat(body).containsOnlyKeys("type", "title", "status", "detail", "instance", "code", "data")
			.containsEntry("detail", "Esperá un momento y probá de nuevo.").containsEntry("data", null);
	}

}
