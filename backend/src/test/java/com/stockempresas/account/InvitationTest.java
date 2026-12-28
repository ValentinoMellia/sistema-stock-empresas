package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Lucía, the administrator of AbstractApiTest, invites Pedro. Ana administers another company. */
class InvitationTest extends AbstractRegistrationTest {

	private static final String INVITATIONS = "/api/v1/invitations";

	private static final String ANA = "ana@prueba.example";

	private static final String LOCK_COMPANIES = "SELECT id FROM company FOR UPDATE";

	private static final String SUSPEND = "UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago'";

	/** Whoever opens the link has not signed in. */
	private Browser visitor;

	@BeforeEach
	void signInAndOpenAnotherBrowser() {
		assertThat(browser.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		visitor = new Browser(port);
		visitor.get("/api/v1/session");
	}

	// The second one starts a minute later, when the first one has passed the limit and waits for the company.
	@Test
	void twoSimultaneousInvitationsLeaveOneRow() {
		var answers = overlapping(LOCK_COMPANIES, () -> invite(PEDRO, "OPERATOR"), () -> {
			await().atMost(Duration.ofSeconds(20)).until(this::someoneWaitsForALock);
			clock.advance(Duration.ofMinutes(1));
			return invite(PEDRO, "SUPERVISOR");
		});

		assertThat(answers).extracting(Answer::status).containsExactly(202, 202);
		assertThat(pending()).hasSize(1);
		assertThat(count("user_invitation")).isEqualTo(1);
		assertThat(mailsTo(PEDRO)).hasSize(2);
	}

	@Test
	void onlyAnAdministratorListsAndInvites() {
		insertUser(companyId, "carla@prueba.example", "OPERATOR");
		insertUser(companyId, "martin@prueba.example", "SUPERVISOR");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");

		for (String email : List.of("carla@prueba.example", "martin@prueba.example", "platform@prueba.example")) {
			var other = new Browser(port);
			assertThat(other.signIn(email, PASSWORD).status()).isEqualTo(200);
			assertThat(other.get(INVITATIONS).error()).isEqualTo("403 NOT_ALLOWED");
			assertThat(other.send("POST", INVITATIONS, invitation(PEDRO, "OPERATOR")).error()).isEqualTo("403 NOT_ALLOWED");
		}
		assertThat(visitor.get(INVITATIONS).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(visitor.send("POST", INVITATIONS, invitation(PEDRO, "OPERATOR")).error())
			.isEqualTo("401 SESSION_REQUIRED");

		assertThat(pending()).isEmpty();
		assertThat(mailsTo(PEDRO)).isEmpty();
		// The refused ones do not count for the limit.
		assertThat(invite(PEDRO, "OPERATOR").status()).isEqualTo(202);
	}

	// The second one belongs to a suspended company, which nobody can replace.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void anEmailWithAnAccountAnswersTheSameAndOnlyGetsANotice(boolean confirmed) {
		Long anaCompany = insertCompany("Kiosco de Ana", CUIT);
		Long anaId = insertUser(anaCompany, ANA, "ADMIN");
		if (!confirmed) {
			jdbc.update("UPDATE app_user SET email_confirmed_at = NULL WHERE id = ?", anaId);
			jdbc.update(SUSPEND + " WHERE id = ?", anaCompany);
		}
		String account = "SELECT concat(u, c) FROM app_user u JOIN company c ON c.id = u.company_id WHERE u.id = " + anaId;
		String before = jdbc.queryForObject(account, String.class);

		var unknown = invite(PEDRO, "OPERATOR");
		var used = invite(ANA, "OPERATOR");

		assertThat(used.status()).isEqualTo(unknown.status()).isEqualTo(202);
		assertThat(used.response().body()).isEqualTo(unknown.response().body()).isEmpty();
		String expiresAt = clock.instant().plus(Duration.ofHours(48)).toString();
		assertThat(content(browser.get(INVITATIONS))).containsExactly(
				Map.of("email", ANA, "role", "OPERATOR", "expiresAt", expiresAt),
				Map.of("email", PEDRO, "role", "OPERATOR", "expiresAt", expiresAt));
		assertThat(lastMailTo(ANA)).startsWith("Ya tenés una cuenta")
			.doesNotContain("http", "token", "Distribuidora", "Lucía", EMAIL);
		assertThat(jdbc.queryForObject(account, String.class)).isEqualTo(before);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
			email | "pedro@prueba.example" | null
			email | "pedro@prueba.example" | " "
			email | "pedro@prueba.example" | "peña@prueba.example"
			email | "pedro@prueba.example" | "pedro@prueba.example,ana@prueba.example"
			role  | "OPERATOR"             | null
			role  | "OPERATOR"             | "PLATFORM_ADMIN"
			role  | "OPERATOR"             | "BOSS"
			role  | "OPERATOR"             | "operator"
			""")
	void namesTheWrongFieldOfAnInvitation(String field, String right, String wrong) {
		assertWrongField(field, browser.send("POST", INVITATIONS, invitation(PEDRO, "OPERATOR").replace(right, wrong)));

		assertThat(count("user_invitation")).isZero();
	}

	@Test
	void limitsTheMailsToOneAddress() {
		invite(PEDRO, "OPERATOR");
		String wholeRow = "SELECT concat(i) FROM user_invitation i";
		String before = jdbc.queryForObject(wholeRow, String.class);
		assertRefused(invite(PEDRO, "ADMIN"), 60);
		assertThat(jdbc.queryForObject(wholeRow, String.class)).isEqualTo(before);
		assertThat(invite("eva@prueba.example", "OPERATOR").status()).isEqualTo(202);
		for (int minute = 1; minute < 5; minute++) {
			clock.advance(Duration.ofMinutes(1));
			assertThat(invite(PEDRO, "OPERATOR").status()).isEqualTo(202);
		}
		clock.advance(Duration.ofMinutes(1));

		assertRefused(invite(PEDRO, "OPERATOR"), 55 * 60);

		assertThat(mailsTo(PEDRO)).hasSize(5);
	}

	// Anyone can ask for those mails, so they must not stop an invitation. Nor the other way around.
	@Test
	void theMailsOfTheRegistrationAreCountedApart() {
		register(CUIT, PEDRO, PASSWORD);
		for (int minute = 1; minute < 5; minute++) {
			clock.advance(Duration.ofMinutes(1));
			assertThat(resend(PEDRO).status()).isEqualTo(202);
		}
		assertThat(resend(PEDRO).status()).isEqualTo(429);

		assertThat(invite(PEDRO, "OPERATOR").status()).isEqualTo(202);

		invite("eva@prueba.example", "OPERATOR");
		assertThat(resend("eva@prueba.example").status()).isEqualTo(202);
	}

	@Test
	void anInvitationThatWasNotStoredDoesNotCountForTheLimit(@Autowired TransactionTemplate transaction) {
		transaction.executeWithoutResult(status -> {
			jdbc.execute(LOCK_COMPANIES);
			assertThat(invite(PEDRO, "OPERATOR").error()).isEqualTo("503 BUSY");
		});
		assertThat(pending()).isEmpty();

		assertThat(invite(PEDRO, "OPERATOR").status()).isEqualTo(202);
	}

	private boolean someoneWaitsForALock() {
		return jdbc.queryForObject("SELECT count(*) > 0 FROM pg_stat_activity WHERE wait_event_type = 'Lock'", Boolean.class);
	}

	private Answer invite(String email, String role) {
		return browser.send("POST", INVITATIONS, invitation(email, role));
	}

	private static String invitation(String email, String role) {
		return "{\"email\":\"%s\",\"role\":\"%s\"}".formatted(email, role);
	}

	private Answer resend(String email) {
		return browser.send("POST", CONFIRMATIONS + "/resend", "{\"email\":\"" + email + "\"}");
	}

	private static void assertRefused(Answer answer, int seconds) {
		assertThat(answer.error()).isEqualTo("429 TOO_MANY_REQUESTS");
		assertThat(answer.response().headers().firstValue("Retry-After")).contains(String.valueOf(seconds));
	}

	private static void assertWrongField(String field, Answer answer) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asInstanceOf(LIST).isNotEmpty()
			.allSatisfy(error -> assertThat(new HashMap<>((Map<?, ?>) error).get("field")).isEqualTo(field));
	}

	/** Status and code. The ones that went well have no body. */
	private static List<String> results(List<Answer> answers) {
		return answers.stream().map(answer -> answer.status() < 300 ? "" + answer.status() : answer.error()).toList();
	}

	/** Everyone in the database, such as "pedro OPERATOR Distribuidora de prueba". */
	private List<String> people() {
		return jdbc.queryForList("""
				SELECT split_part(u.email, '@', 1) || ' ' || u.role || ' ' || c.name
				FROM app_user u JOIN company c ON c.id = u.company_id ORDER BY u.email
				""", String.class);
	}

	private List<String> pending() {
		return jdbc.queryForList("SELECT email || ' ' || role FROM user_invitation WHERE used_at IS NULL ORDER BY email",
				String.class);
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	private static List<Object> emails(Answer answer) {
		return content(answer).stream().map(invitation -> invitation.get("email")).toList();
	}

}
