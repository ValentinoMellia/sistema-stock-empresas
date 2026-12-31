package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.stockempresas.Browser;

class LockoutTest extends AbstractAccountTest {

	@Test
	void waitsAfterTheFifthFailureWithoutLookingAtThePassword() {
		for (int attempt = 1; attempt <= 5; attempt++) {
			assertThat(fail()).isEqualTo("401 BAD_CREDENTIALS");
			assertThat(attempts()).containsEntry("failed_attempts", attempt);
		}
		clearInvocations(passwords);

		var answer = browser.signIn(EMAIL, PASSWORD);

		assertThat(answer.error()).isEqualTo("429 TOO_MANY_REQUESTS");
		assertThat(answer.body()).containsEntry("detail", "Esperá un momento y probá de nuevo.");
		assertThat(retryAfter(answer)).isEqualTo(60);
		verify(passwords, never()).matches(any(), any());
		assertThat(attempts()).containsEntry("failed_attempts", 5);
		assertThat(browser.cookie("JSESSIONID")).isNull();
	}

	@Test
	void doublesTheWaitUpToFifteenMinutesAndForgetsItAfterSigningIn() {
		jdbc.update("UPDATE app_user SET failed_attempts = 4 WHERE id = ?", userId);
		for (int minutes : new int[] { 1, 2, 4, 8, 15, 15 }) {
			assertThat(fail()).isEqualTo("401 BAD_CREDENTIALS");
			clock.advance(Duration.ofMinutes(minutes).minusMillis(500));
			// Half a second left is rounded up: a zero would invite to retry too early.
			assertThat(retryAfter(browser.signIn(EMAIL, PASSWORD))).isEqualTo(1);
			clock.advance(Duration.ofMillis(500));
		}

		assertThat(browser.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		assertThat(attempts()).containsEntry("failed_attempts", 0).containsEntry("locked_until", null);
	}

	@Test
	void countsTwoSimultaneousFailuresAsTwo() {
		overlapping("SELECT id FROM app_user WHERE id = " + userId + " FOR UPDATE",
				() -> new Browser(port).signIn(EMAIL, "wrong"), () -> new Browser(port).signIn(EMAIL, "wrong"));

		assertThat(attempts()).containsEntry("failed_attempts", 2);
	}

	// All of them compare at the same time: more than the 10 connections of the pool.
	@Test
	void stopsAtFiveFailuresWhenManyAttemptsOverlap() {
		assertThat(overlappingFailures(EMAIL)).containsOnly("401 BAD_CREDENTIALS", "429 TOO_MANY_REQUESTS")
			.filteredOn("401 BAD_CREDENTIALS"::equals).hasSize(5);
		assertThat(attempts()).containsEntry("failed_attempts", 5);
	}

	@Test
	void stopsAtFiveFailuresAlsoWithoutAnAccount() {
		assertThat(overlappingFailures("overlap@prueba.example"))
			.containsOnly("401 BAD_CREDENTIALS", "429 TOO_MANY_REQUESTS")
			.filteredOn("401 BAD_CREDENTIALS"::equals).hasSize(5);
	}

	// Without this, the first 429 would tell who has an account.
	@Test
	void answersTheSameWithAndWithoutAnAccount() {
		String unknown = "sequence@prueba.example";
		for (int attempt = 1; attempt <= 4; attempt++) {
			assertThat(whole(unknown, "wrong")).isEqualTo(whole(EMAIL, "wrong")).containsEntry("status", 401);
		}
		for (int minutes : new int[] { 1, 2, 4, 8, 15, 15 }) {
			assertThat(whole(unknown, "wrong")).isEqualTo(whole(EMAIL, "wrong")).containsEntry("status", 401);
			// Asking while waiting does not make the wait longer.
			for (int again = 1; again <= 2; again++) {
				assertThat(whole(unknown, PASSWORD)).isEqualTo(whole(EMAIL, PASSWORD)).containsEntry("status", 429)
					.containsEntry("Retry-After", List.of(String.valueOf(minutes * 60)));
			}
			clock.advance(Duration.ofMinutes(minutes).minusMillis(500));
			assertThat(whole(unknown, PASSWORD)).isEqualTo(whole(EMAIL, PASSWORD))
				.containsEntry("Retry-After", List.of("1"));
			clock.advance(Duration.ofMillis(500));
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class)).isOne();
	}

	@Test
	void makesAnUnknownEmailWaitWithoutComparingNorNamingIt(CapturedOutput output) {
		failFiveTimes("waiting@prueba.example");
		clearInvocations(passwords);

		assertThat(browser.signIn("  WAITING@prueba.example ", PASSWORD).error()).isEqualTo("429 TOO_MANY_REQUESTS");

		verify(passwords, never()).matches(any(), any());
		assertThat(output).doesNotContainIgnoringCase("waiting@prueba.example");
	}

	@Test
	void countsEachUnknownEmailApart() {
		failFiveTimes("first@prueba.example");

		assertThat(browser.signIn("second@prueba.example", "wrong").error()).isEqualTo("401 BAD_CREDENTIALS");
		assertThat(browser.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		assertThat(browser.signIn("first@prueba.example", "wrong").error()).isEqualTo("429 TOO_MANY_REQUESTS");
	}

	/** The answers to many wrong passwords that are compared at the same time. */
	private List<String> overlappingFailures(String email) {
		int attempts = 20;
		var allComparing = new CyclicBarrier(attempts);
		whileComparing(() -> allComparing.await(10, TimeUnit.SECONDS));

		try (var threads = Executors.newFixedThreadPool(attempts)) {
			var requests = Collections.nCopies(attempts, (Callable<String>) () -> new Browser(port).signIn(email, "wrong").error());
			return threads.invokeAll(requests).stream().map(Future::resultNow).toList();
		}
		catch (InterruptedException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@Test
	void comparesThePasswordWithoutATransactionOrAConnection(@Autowired DataSource dataSource) throws SQLException {
		var pool = dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();
		List<String> seen = new CopyOnWriteArrayList<>();
		whileComparing(() -> seen.add(TransactionSynchronizationManager.isActualTransactionActive() + " "
				+ pool.getActiveConnections()));

		browser.signIn(EMAIL, PASSWORD);
		browser.signIn(EMAIL, "wrong");
		browser.signIn("connection@prueba.example", PASSWORD);

		assertThat(seen).containsExactly("false 0", "false 0", "false 0");
	}

	@Test
	void refusesTheRightPasswordWhenTheWaitBeganWhileComparing() {
		whileComparing(() -> changeUser("failed_attempts = 5, locked_until = ?",
				Timestamp.from(clock.instant().plusSeconds(60))));

		assertThat(browser.signIn(EMAIL, PASSWORD).error()).isEqualTo("429 TOO_MANY_REQUESTS");
		assertThat(attempts()).containsEntry("failed_attempts", 5);
		assertThat(browser.cookie("JSESSIONID")).isNull();
	}

	@Test
	void refusesAPasswordThatWasChangedWhileComparing() {
		whileComparing(() -> changeUser("password_hash = ?", "{bcrypt}another hash"));

		assertThat(browser.signIn(EMAIL, PASSWORD).error()).isEqualTo("401 BAD_CREDENTIALS");
	}

	// The detail of PostgreSQL for a broken CHECK includes the whole row, with the email and the hash.
	@Test
	void hidesTheRowWhenTheFailureCannotBeStored(CapturedOutput output) {
		jdbc.execute("ALTER TABLE app_user ADD CONSTRAINT no_failures CHECK (failed_attempts = 0)");
		try {
			var answer = browser.signIn(EMAIL, "wrong");

			assertThat(answer.error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertThat(output).contains("no_failures", (String) answer.body().get("traceId"))
				.doesNotContain(EMAIL, HASH);
		}
		finally {
			jdbc.execute("ALTER TABLE app_user DROP CONSTRAINT no_failures");
		}
	}

	private void whileComparing(Callable<?> action) {
		doAnswer(call -> {
			action.call();
			return call.callRealMethod();
		}).when(passwords).matches(any(), any());
	}

	private int changeUser(String change, Object value) {
		return jdbc.update("UPDATE app_user SET " + change + " WHERE id = ?", value, userId);
	}

	private void failFiveTimes(String email) {
		for (int attempt = 1; attempt <= 5; attempt++) {
			assertThat(browser.signIn(email, "wrong").error()).isEqualTo("401 BAD_CREDENTIALS");
		}
	}

	/** Everything the answer says: its status, its body and its headers. Only what changes every time is left out. */
	private Map<String, Object> whole(String email, String password) {
		var answer = new Browser(port).signIn(email, password);
		Map<String, Object> seen = new HashMap<>(answer.body());
		assertThat(seen.remove("traceId")).isNotNull();
		seen.putAll(answer.response().headers().map());
		seen.keySet().removeIf(name -> name.equalsIgnoreCase("Date") || name.equalsIgnoreCase("Set-Cookie"));
		// HttpClient keeps the names as they came. This one is read by the test.
		answer.response().headers().firstValue("Retry-After").ifPresent(wait -> seen.put("Retry-After", List.of(wait)));
		return seen;
	}

	private String fail() {
		return browser.signIn(EMAIL, "wrong").error();
	}

	private long retryAfter(Browser.Answer answer) {
		return answer.response().headers().firstValueAsLong("Retry-After").orElse(-1);
	}

}
