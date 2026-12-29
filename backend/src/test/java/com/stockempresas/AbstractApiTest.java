package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.stockempresas.Browser.Answer;

/** Real port and real PostgreSQL. Each test starts with one company and its administrator, and deletes its rows. */
// On a busy machine a mail accepted after 2 seconds would be sent again, and some tests count the mails.
// The tests send many requests in a minute, all from one address: RateLimitTest is the one with real limits.
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
		"spring.mail.properties.mail.smtp.timeout=30000", "app.rate-limit.per-person.requests=1000000",
		"app.rate-limit.sign-in.requests=1000000", "app.rate-limit.registration.requests=1000000",
		"app.rate-limit.codes.requests=1000000" })
@Import(AbstractApiTest.Configuration.class)
@ExtendWith(OutputCaptureExtension.class)
public abstract class AbstractApiTest {

	protected static final String EMAIL = "lucia@prueba.example";

	protected static final String PASSWORD = "correct-password-1";

	protected static final String HASH = "{bcrypt}" + new BCryptPasswordEncoder(4).encode(PASSWORD);

	@Autowired
	protected MovableClock clock;

	@LocalServerPort
	protected int port;

	@Autowired
	protected JdbcTemplate jdbc;

	@Autowired
	private TransactionTemplate transaction;

	protected Browser browser;

	protected Long companyId;

	protected Long userId;

	@BeforeEach
	void createAccount() {
		browser = new Browser(port);
		companyId = insertCompany("Distribuidora de prueba", "30999999990");
		userId = insertUser(companyId, EMAIL, "ADMIN");
	}

	// The movements cannot be deleted: a trigger forbids it. TRUNCATE does not fire it.
	@AfterEach
	void deleteEverything() {
		jdbc.execute("TRUNCATE company CASCADE");
	}

	protected Long insertCompany(String name, String cuit) {
		return jdbc.queryForObject("""
				INSERT INTO company (name, cuit, type, sells_to_companies)
				VALUES (?, ?, 'DISTRIBUTOR', true) RETURNING id
				""", Long.class, name, cuit);
	}

	protected Long insertUser(Long companyId, String email, String role) {
		return jdbc.queryForObject("""
				INSERT INTO app_user (company_id, name, email, phone, password_hash, role, email_confirmed_at)
				VALUES (?, 'Lucía Prueba', ?, '3510000000', ?, ?, now()) RETURNING id
				""", Long.class, companyId, email, HASH, role);
	}

	/**
	 * Runs the SQL in a transaction that stays open until every request waits for its locks. The
	 * requests overlap for sure, without depending on timing.
	 */
	@SafeVarargs
	protected final List<Answer> overlapping(String sql, Supplier<Answer>... requests) {
		var answers = transaction.execute(status -> {
			jdbc.execute(sql);
			var running = Stream.of(requests).map(CompletableFuture::supplyAsync).toList();
			waitUntilBlocked(requests.length);
			return running;
		});
		return answers.stream().map(CompletableFuture::join).toList();
	}

	protected final void waitUntilBlocked(int requests) {
		long limit = System.nanoTime() + Duration.ofSeconds(20).toNanos();
		while (waitingForALock() < requests) {
			assertThat(System.nanoTime()).as("every request reaches the lock").isLessThan(limit);
			Thread.onSpinWait();
		}
	}

	private int waitingForALock() {
		return jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'", Integer.class);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Configuration {

		@Bean
		@ServiceConnection
		PostgreSQLContainer apiDatabase() {
			return new PostgreSQLContainer("postgres:18-alpine");
		}

		@Bean
		@Primary
		MovableClock movableClock() {
			return new MovableClock();
		}

	}

	public static class MovableClock extends Clock {

		private Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

		public void advance(Duration time) {
			now = now.plus(time);
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			throw new UnsupportedOperationException();
		}

	}

}
