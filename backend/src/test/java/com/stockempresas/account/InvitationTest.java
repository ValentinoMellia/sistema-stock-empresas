package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Lucía, the administrator of AbstractApiTest, invites Pedro. Ana administers another company. */
class InvitationTest extends AbstractRegistrationTest {

	private static final String INVITATIONS = "/api/v1/invitations";

	private static final String CHECK = INVITATIONS + "/check";

	private static final String ACCEPT = INVITATIONS + "/accept";

	private static final String ANA = "ana@prueba.example";

	private static final String LOCK_COMPANIES = "SELECT id FROM company FOR UPDATE";

	private static final String SUSPEND = "UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago'";

	private static final String NEW_PASSWORD = "password-of-pedro";

	/** Whoever opens the link has not signed in. */
	private Browser visitor;

	@BeforeEach
	void signInAndOpenAnotherBrowser() {
		assertThat(browser.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		visitor = new Browser(port);
		visitor.get("/api/v1/session");
	}

	@ParameterizedTest
	@ValueSource(strings = { "ADMIN", "SUPERVISOR", "OPERATOR" })
	void invitesChecksAcceptsAndSignsIn(String role) {
		var invited = invite("  PEDRO@prueba.example ", role);
		assertThat(invited.status()).isEqualTo(202);
		assertThat(invited.response().body()).isEmpty();
		assertThat(lastMailTo(PEDRO)).startsWith("Te invitaron a una empresa").contains("48 horas")
			.contains("http://localhost:8081/invitation#token=").doesNotContain("Distribuidora", "Lucía", EMAIL);
		String token = tokenSentTo(PEDRO);
		assertThat(token).matches("[A-Za-z0-9_-]{43}");

		var checked = check(token);
		assertThat(checked.status()).isEqualTo(200);
		assertThat(checked.body()).isEqualTo(Map.of("company", "Distribuidora de prueba", "email", PEDRO));

		var accepted = accept(token);
		assertThat(accepted.status()).isEqualTo(204);
		assertThat(accepted.response().body()).isEmpty();
		assertThat(visitor.get("/api/v1/session").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(people()).containsExactly("lucia ADMIN Distribuidora de prueba", "pedro " + role + " Distribuidora de prueba");
		assertThat(jdbc.queryForMap("SELECT name, phone, active, two_factor FROM app_user WHERE email = ?", PEDRO))
			.isEqualTo(Map.of("name", "Pedro Prueba", "phone", "+5493510000000", "active", true, "two_factor", false));
		assertThat(visitor.signIn(PEDRO, NEW_PASSWORD).body()).isEqualTo(Map.of("name", "Pedro Prueba", "role", role,
				"company", "Distribuidora de prueba", "sellsToCompanies", true, "twoFactor", false));
	}

	@Test
	void worksOnce() {
		String token = tokenFor(PEDRO, "OPERATOR");
		assertThat(accept(token).status()).isEqualTo(204);

		assertUseless(token);

		assertThat(people()).hasSize(2);
	}

	@Test
	void onlyOneOfTwoSimultaneousAcceptancesCreatesThePerson() {
		String token = tokenFor(PEDRO, "OPERATOR");

		var answers = overlapping(LOCK_COMPANIES, () -> accept(token), () -> accept(token));

		assertThat(results(answers)).containsExactlyInAnyOrder("204", "404 INVALID_INVITATION");
		assertThat(people()).hasSize(2);
		assertThat(pending()).isEmpty();
	}

	@Test
	void expiresAfterFortyEightHours() {
		String token = tokenFor(PEDRO, "OPERATOR");
		String other = tokenFor("eva@prueba.example", "OPERATOR");
		clock.advance(Duration.ofHours(48).minusSeconds(1));
		assertThat(check(token).status()).isEqualTo(200);
		assertThat(accept(other).status()).isEqualTo(204);
		clock.advance(Duration.ofSeconds(1));

		assertUseless(token);

		assertThat(people()).noneMatch(person -> person.startsWith("pedro"));
	}

	@Test
	void invitingAgainRenewsTheSameRowAndTheOldLinkDies() {
		String oldToken = tokenFor(PEDRO, "OPERATOR");
		Long row = jdbc.queryForObject("SELECT id FROM user_invitation", Long.class);
		clock.advance(Duration.ofHours(48));

		String token = tokenFor(PEDRO, "SUPERVISOR");

		assertThat(jdbc.queryForObject("SELECT id FROM user_invitation", Long.class)).isEqualTo(row);
		assertUseless(oldToken);
		clock.advance(Duration.ofHours(48).minusSeconds(1));
		assertThat(accept(token).status()).isEqualTo(204);
		assertThat(people()).contains("pedro SUPERVISOR Distribuidora de prueba");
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
		assertThat(visitor.get(CHECK).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(visitor.get(ACCEPT).error()).isEqualTo("401 SESSION_REQUIRED");

		assertThat(pending()).isEmpty();
		assertThat(mailsTo(PEDRO)).isEmpty();
		// The refused ones do not count for the limit.
		assertThat(invite(PEDRO, "OPERATOR").status()).isEqualTo(202);
	}

	@Test
	void asksForTheCsrfToken() {
		String token = tokenFor(PEDRO, "OPERATOR");

		assertThat(browser.sendWithoutCsrf("POST", INVITATIONS, invitation("eva@prueba.example", "OPERATOR")).error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(visitor.sendWithoutCsrf("POST", CHECK, "{\"token\":\"" + token + "\"}").error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(visitor.sendWithoutCsrf("POST", ACCEPT, acceptance(token)).error()).isEqualTo("403 INVALID_CSRF");

		assertThat(pending()).containsExactly(PEDRO + " OPERATOR");
		assertThat(people()).hasSize(1);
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

	// Otherwise anyone could keep an employee out by registering with their email.
	@Test
	void acceptingReplacesAnAccountWithoutConfirming() {
		register(CUIT, PEDRO, "password-of-the-attacker");
		String code = codeSentTo(PEDRO);
		String token = tokenFor(PEDRO, "OPERATOR");

		assertThat(accept(token).status()).isEqualTo(204);

		assertThat(people()).containsExactly("lucia ADMIN Distribuidora de prueba", "pedro OPERATOR Distribuidora de prueba");
		assertThat(count("company")).isEqualTo(1);
		assertThat(confirm(PEDRO, code, "password-of-the-attacker").error()).isEqualTo("401 INVALID_CODE");
		assertThat(visitor.signIn(PEDRO, "password-of-the-attacker").error()).isEqualTo("401 BAD_CREDENTIALS");
		assertThat(visitor.signIn(PEDRO, NEW_PASSWORD).status()).isEqualTo(200);
	}

	// Replacing an account deletes its company: it only works while nobody else is there.
	@Test
	void whoeverHasNotConfirmedIsAlwaysAloneInTheirCompany() {
		register(CUIT, PEDRO, PASSWORD);
		assertThat(visitor.signIn(PEDRO, PASSWORD).error()).isEqualTo("403 EMAIL_NOT_CONFIRMED");
		assertThat(visitor.send("POST", INVITATIONS, invitation(ANA, "OPERATOR")).error())
			.isEqualTo("401 SESSION_REQUIRED");
		accept(tokenFor(ANA, "ADMIN"));

		assertThat(jdbc.queryForList("""
				SELECT u.email FROM app_user u WHERE u.email_confirmed_at IS NULL
				AND EXISTS (SELECT 1 FROM app_user other WHERE other.company_id = u.company_id AND other.id <> u.id)
				""")).isEmpty();
		assertThat(jdbc.queryForList("SELECT email FROM app_user WHERE email_confirmed_at IS NULL", String.class))
			.containsExactly(PEDRO);
	}

	@Test
	void anEmailThatConfirmedItsOwnAccountMeanwhileCannotAccept() {
		String token = tokenFor(PEDRO, "OPERATOR");
		register(CUIT, PEDRO, PASSWORD);
		assertThat(confirm(PEDRO, codeSentTo(PEDRO), PASSWORD).status()).isEqualTo(204);

		assertUseless(token);

		assertThat(people()).containsExactly("lucia ADMIN Distribuidora de prueba", "pedro ADMIN Kiosco Los Pinos");
	}

	// The confirmation ends while the acceptance waits for the row of the account.
	@Test
	void doesNotReplaceAnAccountConfirmedWhileWaiting() {
		String token = tokenFor(PEDRO, "OPERATOR");
		register(CUIT, PEDRO, PASSWORD);

		var answers = overlapping("UPDATE app_user SET email_confirmed_at = now() WHERE email = '" + PEDRO + "'",
				() -> accept(token));

		assertThat(results(answers)).containsExactly("404 INVALID_INVITATION");
		assertThat(people()).containsExactly("lucia ADMIN Distribuidora de prueba", "pedro ADMIN Kiosco Los Pinos");
		assertThat(pending()).hasSize(1);
	}

	// Pedro registered his own company without confirming. Accepting would delete it, and its suspension with it.
	@Test
	void doesNotReplaceACompanySuspendedWhileWaiting() {
		String token = tokenFor(PEDRO, "OPERATOR");
		register(CUIT, PEDRO, PASSWORD);

		var answers = overlapping("LOCK TABLE company IN SHARE MODE", suspensionOf(CUIT), () -> {
			waitUntilBlocked(1);
			return accept(token);
		});

		assertThat(answers).extracting(Answer::status).containsExactly(200, 404);
		assertThat(jdbc.queryForList("SELECT suspension_reason FROM company WHERE cuit = ?", String.class, CUIT))
			.containsExactly("Falta de pago");
		assertThat(registered()).hasSize(1).first().asString().contains(PEDRO);
	}

	// The email has no account in the first case and one without confirming in the second one.
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void acceptingAndRegisteringAtOnceLeaveOneAccount(boolean registeredBefore) {
		if (registeredBefore) {
			register(OTHER_CUIT, PEDRO, PASSWORD);
			clock.advance(Duration.ofMinutes(1));
		}
		String token = tokenFor(PEDRO, "OPERATOR");

		var answers = overlapping("LOCK TABLE app_user IN SHARE ROW EXCLUSIVE MODE; " + LOCK_COMPANIES,
				() -> accept(token), () -> register(CUIT, PEDRO, PASSWORD));

		// Whoever goes second, the invitation wins: it replaces the registration, or the registration finds it.
		assertThat(results(answers)).containsExactly("204", "202");
		assertThat(people()).containsExactly("lucia ADMIN Distribuidora de prueba", "pedro OPERATOR Distribuidora de prueba");
		assertThat(count("company")).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "UPDATE app_user SET active = false WHERE email = 'lucia@prueba.example'",
			"UPDATE app_user SET role = 'SUPERVISOR' WHERE email = 'lucia@prueba.example'", SUSPEND })
	void diesWithThePermissionOfWhoeverInvited(String change) {
		String token = tokenFor(PEDRO, "ADMIN");
		jdbc.update(change);

		assertUseless(token);

		assertThat(people()).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "UPDATE app_user SET active = false", "UPDATE app_user SET role = 'SUPERVISOR'", SUSPEND })
	void looksAgainAtWhoeverInvitedAfterWaiting(String change) {
		String token = tokenFor(PEDRO, "ADMIN");

		var answers = overlapping(change + "; " + LOCK_COMPANIES, () -> accept(token),
				() -> invite("eva@prueba.example", "ADMIN"));

		assertThat(results(answers)).containsExactly("404 INVALID_INVITATION", "403 NOT_ALLOWED");
		assertThat(people()).hasSize(1);
		assertThat(pending()).containsExactly(PEDRO + " ADMIN");
		assertThat(mailsTo("eva@prueba.example")).isEmpty();
	}

	@Test
	void anotherAdministratorRenewsItInTheirName() {
		insertUser(companyId, "carla@prueba.example", "ADMIN");
		String oldToken = tokenFor(PEDRO, "OPERATOR");
		jdbc.update("UPDATE app_user SET active = false WHERE id = ?", userId);
		assertUseless(oldToken);
		clock.advance(Duration.ofMinutes(1));
		browser = new Browser(port);
		browser.signIn("carla@prueba.example", PASSWORD);

		assertThat(accept(tokenFor(PEDRO, "OPERATOR")).status()).isEqualTo(204);
	}

	// A renewal and an acceptance need the company and the invitation. In another order they would block each other:
	// the acceptance starts when the renewal already waits for the company, so it would take the invitation first.
	@Test
	void acceptingAndRenewingAtOnceNeverFail() {
		String token = tokenFor(PEDRO, "OPERATOR");
		clock.advance(Duration.ofMinutes(1));

		var answers = overlapping(LOCK_COMPANIES, () -> {
			await().atMost(Duration.ofSeconds(20)).until(this::someoneWaitsForALock);
			return accept(token);
		}, () -> invite(PEDRO, "SUPERVISOR"));

		assertThat(results(answers)).containsExactly("404 INVALID_INVITATION", "202");
		assertThat(people()).hasSize(1);
		assertThat(pending()).containsExactly(PEDRO + " SUPERVISOR");
	}

	@Test
	void ignoresTheDataThatTheScreenCannotDecide() {
		Long otherId = insertCompany("Otra empresa", CUIT);
		String token = tokenFor(PEDRO, "OPERATOR");
		String extra = "{\"role\":\"ADMIN\",\"email\":\"" + ANA + "\",\"companyId\":" + otherId + ",\"company\":{\"id\":"
				+ otherId + "},";

		assertThat(visitor.send("POST", ACCEPT, acceptance(token).replace("{", extra)).status()).isEqualTo(204);

		assertThat(people()).containsExactly("lucia ADMIN Distribuidora de prueba", "pedro OPERATOR Distribuidora de prueba");
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"token\":null}", "{\"token\":\"\"}", "{\"token\":\" \"}" })
	void namesAMissingToken(String json) {
		assertWrongField("token", visitor.send("POST", CHECK, json));
		assertWrongField("token", visitor.send("POST", ACCEPT,
				json.equals("{}") ? acceptance("x").replace("\"token\":\"x\",", "")
						: acceptance("x").replace("\"token\":\"x\"", json.substring(1, json.length() - 1))));
	}

	@Test
	void aWrongTokenIsNotFoundAndHashesNoPassword() {
		String token = tokenFor(PEDRO, "OPERATOR");
		String hash = jdbc.queryForObject("SELECT token_hash FROM user_invitation", String.class);
		Mockito.clearInvocations(passwords);

		for (String wrong : List.of(token.substring(1), token + "A", token + "=", " " + token, token.toUpperCase(), hash,
				"A".repeat(43), "x".repeat(5000), "ñ' OR 1=1 --", "\\u0000")) {
			assertUseless(wrong);
		}

		verify(passwords, never()).encode(any());
		assertThat(check(token).status()).isEqualTo(200);
	}

	@Test
	void hashesThePasswordOutsideTheTransaction() {
		String token = tokenFor(PEDRO, "OPERATOR");
		List<Boolean> insideATransaction = new ArrayList<>();
		doAnswer(call -> {
			insideATransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
			return call.callRealMethod();
		}).when(passwords).encode(any());

		accept(token);

		assertThat(insideATransaction).containsExactly(false);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
			name     | "Pedro Prueba"      | null
			name     | "Pedro Prueba"      | " "
			name     | "Pedro Prueba"      | "Pedro\\u202e"
			phone    | "+5493510000000"    | null
			phone    | "+5493510000000"    | " "
			phone    | "+5493510000000"    | "351casa0000"
			password | "password-of-pedro" | null
			password | "password-of-pedro" | "eleven-char"
			password | "password-of-pedro" | "ááááááááááááááááááááááááááááááááááááa"
			""")
	void namesTheWrongFieldAndTheInvitationStillWorks(String field, String right, String wrong) {
		String token = tokenFor(PEDRO, "OPERATOR");

		assertWrongField(field, visitor.send("POST", ACCEPT, acceptance(token).replace(right, wrong)));

		assertThat(people()).hasSize(1);
		assertThat(accept(token).status()).isEqualTo(204);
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
	void listsThePendingOnesOfTheCompanyAndNothingAboutTheToken() {
		Long otherId = insertCompany("Kiosco de Ana", CUIT);
		insertUser(otherId, ANA, "ADMIN");
		accept(tokenFor("used@prueba.example", "OPERATOR"));
		invite("b@prueba.example", "ADMIN");
		clock.advance(Duration.ofHours(48));
		invite("a@prueba.example", "OPERATOR");
		var ana = new Browser(port);
		ana.signIn(ANA, PASSWORD);
		ana.send("POST", INVITATIONS, invitation("c@prueba.example", "OPERATOR"));

		var answer = browser.get(INVITATIONS);

		assertThat(answer.body()).containsOnlyKeys("content", "page")
			.containsEntry("page", Map.of("size", 20, "number", 0, "totalElements", 2, "totalPages", 1));
		// The second one expires right now.
		assertThat(content(answer)).containsExactly(
				Map.of("email", "a@prueba.example", "role", "OPERATOR", "expiresAt",
						clock.instant().plus(Duration.ofHours(48)).toString()),
				Map.of("email", "b@prueba.example", "role", "ADMIN", "expiresAt", clock.instant().toString()));
		assertThat(emails(browser.get(INVITATIONS + "?sort=email,desc"))).containsExactly("b@prueba.example", "a@prueba.example");
		assertThat(emails(browser.get(INVITATIONS + "?sort=expiresAt,asc"))).containsExactly("b@prueba.example", "a@prueba.example");
		assertThat(emails(browser.get(INVITATIONS + "?size=1&page=1"))).containsExactly("b@prueba.example");
		assertThat(emails(ana.get(INVITATIONS))).containsExactly("c@prueba.example");
		for (String sort : List.of("tokenHash,asc", "role,asc", "company.name,asc", "email")) {
			assertWrongField("sort", browser.get(INVITATIONS + "?sort=" + sort));
		}
	}

	@Test
	void keepsTheInvitationWhenTheMailFailsAndRenewingWorks() {
		mailServerFails(100);
		try {
			assertThat(invite(PEDRO, "OPERATOR").error()).isEqualTo("503 MAIL_UNAVAILABLE");
		}
		finally {
			mailServerFails(0);
		}
		assertThat(pending()).containsExactly(PEDRO + " OPERATOR");
		assertRefused(invite(PEDRO, "OPERATOR"), 60);
		clock.advance(Duration.ofMinutes(1));

		assertThat(accept(tokenFor(PEDRO, "OPERATOR")).status()).isEqualTo(204);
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

	// Anyone can register a company, so its invitations must not stop the ones of another.
	@Test
	void anotherCompanyDoesNotSpendTheLimit() {
		insertUser(insertCompany("Kiosco de Ana", CUIT), ANA, "ADMIN");
		var ana = new Browser(port);
		assertThat(ana.signIn(ANA, PASSWORD).status()).isEqualTo(200);
		for (int minute = 0; minute < 5; minute++) {
			clock.advance(Duration.ofMinutes(1));
			assertThat(ana.send("POST", INVITATIONS, invitation(PEDRO, "OPERATOR")).status()).isEqualTo(202);
		}
		assertRefused(ana.send("POST", INVITATIONS, invitation(PEDRO, "OPERATOR")), 56 * 60);

		assertThat(invite(PEDRO, "OPERATOR").status()).isEqualTo(202);
		assertRefused(invite(PEDRO, "SUPERVISOR"), 60);
		clock.advance(Duration.ofMinutes(1));
		assertThat(accept(tokenFor(PEDRO, "SUPERVISOR")).status()).isEqualTo(204);

		assertThat(people()).contains("pedro SUPERVISOR Distribuidora de prueba");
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

	@Test
	void neverStoresTheTokenNorLogsItOrTheEmails(CapturedOutput output) throws Exception {
		insertUser(insertCompany("Kiosco de Ana", CUIT), ANA, "ADMIN");
		var answers = new ArrayList<Answer>();
		answers.add(invite(PEDRO, "OPERATOR"));
		String token = tokenSentTo(PEDRO);
		String row = jdbc.queryForObject("SELECT concat(i) FROM user_invitation i", String.class);
		assertThat(row).doesNotContain(token).contains(HexFormat.of()
			.formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))));
		answers.add(invite(PEDRO, "OPERATOR"));
		answers.add(invite(ANA, "OPERATOR"));
		answers.add(accept(token + "A"));
		answers.add(visitor.send("POST", ACCEPT, acceptance(token).replace(NEW_PASSWORD, "eleven-char")));
		answers.add(accept(token));
		answers.add(accept(token));
		mailServerFails(100);
		try {
			answers.add(invite("eva@prueba.example", "OPERATOR"));
		}
		finally {
			mailServerFails(0);
		}

		assertThat(answers).extracting(Answer::status).containsExactly(202, 429, 202, 404, 400, 204, 404, 503);
		String[] secrets = { token, PEDRO, ANA, EMAIL, "eva@prueba.example", NEW_PASSWORD, "eleven-char", "Pedro Prueba" };
		assertThat(output).contains("Invitation stored. companyId=" + companyId + " by=" + userId, "Invitation accepted. userId=")
			.doesNotContain(secrets);
		assertThat(answers).allSatisfy(answer -> assertThat(answer.response().body()).doesNotContain(secrets));
		assertThat(Stream.of(new InvitationRequest(PEDRO, "OPERATOR"), new InvitationCheckRequest(token),
				new AcceptInvitationRequest(token, "Pedro Prueba", "+5493510000000", NEW_PASSWORD)))
			.allSatisfy(request -> assertThat(request.toString()).endsWith("[hidden]"));
	}

	@Test
	void anInvitedAdministratorCountsOnlyAfterAccepting() {
		String token = tokenFor(PEDRO, "ADMIN");
		assertThat(leave().error()).isEqualTo("409 LAST_ADMIN");
		accept(token);

		assertThat(leave().status()).isEqualTo(204);

		assertThat(jdbc.queryForObject("SELECT active FROM app_user WHERE id = ?", Boolean.class, userId)).isFalse();
	}

	private boolean someoneWaitsForALock() {
		return jdbc.queryForObject("SELECT count(*) > 0 FROM pg_stat_activity WHERE wait_event_type = 'Lock'", Boolean.class);
	}

	private Answer leave() {
		return browser.send("POST", "/api/v1/users/" + userId + "/deactivate", "");
	}

	private Answer invite(String email, String role) {
		return browser.send("POST", INVITATIONS, invitation(email, role));
	}

	private static String invitation(String email, String role) {
		return "{\"email\":\"%s\",\"role\":\"%s\"}".formatted(email, role);
	}

	private Answer check(String token) {
		return visitor.send("POST", CHECK, "{\"token\":\"" + token + "\"}");
	}

	private Answer accept(String token) {
		return visitor.send("POST", ACCEPT, acceptance(token));
	}

	private static String acceptance(String token) {
		return "{\"token\":\"%s\",\"name\":\"Pedro Prueba\",\"phone\":\"+5493510000000\",\"password\":\"%s\"}"
			.formatted(token, NEW_PASSWORD);
	}

	private Answer resend(String email) {
		return browser.send("POST", CONFIRMATIONS + "/resend", "{\"email\":\"" + email + "\"}");
	}

	/** Invites and reads the link that arrived. */
	private String tokenFor(String email, String role) {
		assertThat(invite(email, role).status()).isEqualTo(202);
		return tokenSentTo(email);
	}

	private String tokenSentTo(String email) {
		var link = Pattern.compile("/invitation#token=(\\S+)").matcher(lastMailTo(email));
		assertThat(link.find()).as("a link in the mail").isTrue();
		return link.group(1);
	}

	/** Both operations answer the same, whatever the reason. */
	private void assertUseless(String token) {
		for (var answer : List.of(check(token), accept(token))) {
			assertThat(answer.error()).isEqualTo("404 INVALID_INVITATION");
			assertThat(answer.body()).containsEntry("detail", "La invitación no sirve o venció. Pedí otra.")
				.containsEntry("data", null);
		}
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
