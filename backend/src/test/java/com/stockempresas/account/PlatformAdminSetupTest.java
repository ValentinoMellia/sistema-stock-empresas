package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import jakarta.validation.Validator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser.Answer;

/** The rows of each test are deleted at the end, so each one starts the application again by running what it runs. */
@TestPropertySource(properties = { "PLATFORM_ADMIN_EMAIL= Sol@Prueba.example ",
		"PLATFORM_ADMIN_PASSWORD=" + PlatformAdminSetupTest.FIRST_PASSWORD })
class PlatformAdminSetupTest extends AbstractApiTest {

	static final String FIRST_PASSWORD = "platform-password-1";

	private static final String SOL = "sol@prueba.example";

	@Autowired
	private List<ApplicationRunner> runners;

	@Autowired
	private AppUserRepository users;

	@Autowired
	private PasswordEncoder passwords;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private Validator validator;

	// The application already created it when it started, before the first test only.
	@BeforeEach
	void deleteThePlatformAdministrators() {
		jdbc.update("DELETE FROM app_user WHERE role = 'PLATFORM_ADMIN'");
	}

	@Test
	void createsAnAccountThatCanSignIn() {
		start();

		assertThat(browser.signIn(SOL, FIRST_PASSWORD).body()).containsEntry("role", "PLATFORM_ADMIN")
			.containsEntry("company", null);
		assertThat(browser.get("/api/v1/platform/companies").status()).isEqualTo(200);
		assertThat(jdbc.queryForObject("SELECT email_confirmed_at FROM app_user WHERE email = ?", Timestamp.class, SOL)
			.toInstant()).isEqualTo(clock.instant());
		assertThat(jdbc.queryForObject("SELECT password_hash FROM app_user WHERE email = ?", String.class, SOL))
			.startsWith("{bcrypt}");
	}

	@Test
	void startingAgainChangesNothing() {
		start();
		var before = accounts();

		startWith(SOL, "another-password-2");

		assertThat(accounts()).isEqualTo(before);
		assertThat(browser.signIn(SOL, FIRST_PASSWORD).status()).isEqualTo(200);
	}

	@Test
	void leavesTheAccountOfSomeoneOfACompanyAsItIs(CapturedOutput output) {
		var before = accounts();

		startWith(EMAIL, FIRST_PASSWORD);

		assertThat(accounts()).isEqualTo(before);
		assertThat(output.toString())
			.contains("Platform administrator not created: the email belongs to someone of a company. userId=" + userId)
			.doesNotContain(EMAIL, FIRST_PASSWORD);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "null", textBlock = """
			null               | platform-password-1 | is missing
			''                 | platform-password-1 | is missing
			sol@prueba.example | null                | is missing
			sol@prueba.example | ''                  | is missing
			''                 | ''                  | is missing
			sol@prueba.example | eleven-char         | is not valid: [password]
			sol                | platform-password-1 | is not valid: [email]
			""")
	void startsWithoutTheAccountWhenAValueIsMissingOrWrong(String email, String password, String reason,
			CapturedOutput output) {
		startWith(email, password);

		assertThat(accounts()).hasSize(1);
		assertThat(output.toString()).contains("Platform administrator not created: ").contains(reason)
			.doesNotContain(SOL, FIRST_PASSWORD, "eleven-char");
	}

	// Both find no account. The second one waits for the first instead of failing with a repeated email.
	@Test
	void twoStartsAtOnceCreateOneAccount() {
		Supplier<Answer> start = () -> {
			start();
			return null;
		};

		overlapping("LOCK TABLE app_user IN SHARE MODE", start, start);

		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE role = 'PLATFORM_ADMIN'", Integer.class))
			.isEqualTo(1);
	}

	/** With the values of the environment, as Spring Boot does it. */
	private void start() {
		runners.forEach(runner -> {
			try {
				runner.run(new DefaultApplicationArguments());
			}
			catch (Exception ex) {
				throw new IllegalStateException(ex);
			}
		});
	}

	private void startWith(String email, String password) {
		new PlatformAdminSetup(new PlatformAdminProperties(email, password), users, passwords, transaction, validator, clock)
			.run(new DefaultApplicationArguments());
	}

	private List<Map<String, Object>> accounts() {
		return jdbc.queryForList("SELECT * FROM app_user ORDER BY id");
	}

}
