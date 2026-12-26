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
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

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

	// Holding the row makes both requests overlap for sure, without depending on timing.
	@Test
	void countsTwoSimultaneousFailuresAsTwo(@Autowired PlatformTransactionManager transactions) {
		var requests = new TransactionTemplate(transactions).execute(status -> {
			jdbc.queryForList("SELECT id FROM app_user WHERE id = ? FOR UPDATE", userId);
			var both = CompletableFuture.allOf(failInAnotherBrowser(), failInAnotherBrowser());
			long limit = System.nanoTime() + Duration.ofSeconds(20).toNanos();
			while (waitingForALock() < 2) {
				assertThat(System.nanoTime()).as("both requests reach the row").isLessThan(limit);
				Thread.onSpinWait();
			}
			return both;
		});
		requests.join();

		assertThat(attempts()).containsEntry("failed_attempts", 2);
	}

	// All of them compare at the same time: more than the 10 connections of the pool.
	@Test
	void stopsAtFiveFailuresWhenManyAttemptsOverlap() {
		int attempts = 20;
		var allComparing = new CyclicBarrier(attempts);
		whileComparing(() -> allComparing.await(10, TimeUnit.SECONDS));

		List<String> answers;
		try (var threads = Executors.newFixedThreadPool(attempts)) {
			var requests = Collections.nCopies(attempts, (Callable<String>) () -> new Browser(port).signIn(EMAIL, "wrong").error());
			answers = threads.invokeAll(requests).stream().map(Future::resultNow).toList();
		}
		catch (InterruptedException ex) {
			throw new IllegalStateException(ex);
		}

		assertThat(answers).containsOnly("401 BAD_CREDENTIALS", "429 TOO_MANY_REQUESTS")
			.filteredOn("401 BAD_CREDENTIALS"::equals).hasSize(5);
		assertThat(attempts()).containsEntry("failed_attempts", 5);
	}

	@Test
	void comparesThePasswordWithoutATransactionOrAConnection(@Autowired DataSource dataSource) throws SQLException {
		var pool = dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();
		List<String> seen = new CopyOnWriteArrayList<>();
		whileComparing(() -> seen.add(TransactionSynchronizationManager.isActualTransactionActive() + " "
				+ pool.getActiveConnections()));

		browser.signIn(EMAIL, PASSWORD);
		browser.signIn(EMAIL, "wrong");
		browser.signIn("nobody@prueba.example", PASSWORD);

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

	private String fail() {
		return browser.signIn(EMAIL, "wrong").error();
	}

	private CompletableFuture<Void> failInAnotherBrowser() {
		return CompletableFuture.runAsync(() -> new Browser(port).signIn(EMAIL, "wrong"));
	}

	private int waitingForALock() {
		return jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'", Integer.class);
	}

	private long retryAfter(Browser.Answer answer) {
		return answer.response().headers().firstValueAsLong("Retry-After").orElse(-1);
	}

}
