package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

@Testcontainers
class RegistrationTest extends AbstractAccountTest {

	private static final String REGISTRATIONS = "/api/v1/registrations";

	private static final String CONFIRMATIONS = "/api/v1/email-confirmations";

	private static final String CUIT = "30111111118";

	private static final String OTHER_CUIT = "30222222229";

	private static final String PEDRO = "pedro@prueba.example";

	@Container
	static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.35.1")
		.withExposedPorts(1025, 8025)
		.withEnv("MP_ENABLE_CHAOS", "true")
		.waitingFor(Wait.forHttp("/readyz").forPort(8025));

	private RestClient mailpit;

	@DynamicPropertySource
	static void mailServer(DynamicPropertyRegistry properties) {
		properties.add("spring.mail.host", MAILPIT::getHost);
		properties.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
		// The failures of one test must not open the circuit breaker for the next ones.
		properties.add("app.mail.window-size", () -> 1000);
	}

	@BeforeEach
	void startWithAnEmptyInbox() {
		mailpit = RestClient.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + "/api/v1");
		mailpit.delete().uri("/messages").retrieve().toBodilessEntity();
		browser.get("/api/v1/session");
	}

	@Test
	void storesTheCompanyAndItsAdministratorWithoutConfirming() {
		var answer = register(CUIT, "  PEDRO@prueba.example ", PASSWORD);

		assertThat(answer.status()).isEqualTo(202);
		assertThat(answer.response().body()).isEmpty();
		assertThat(registered()).containsExactly(
				"Kiosco Los Pinos|30111111118|RETAILER|f|f|Pedro Prueba|pedro@prueba.example|+5493510000000|ADMIN|t|unconfirmed");
		assertThat(browser.signIn(PEDRO, PASSWORD).error()).isEqualTo("403 EMAIL_NOT_CONFIRMED");
	}

	@ParameterizedTest
	@CsvSource({ "MANUFACTURER,true", "DISTRIBUTOR,true", "SUBDISTRIBUTOR,true", "RETAILER,false" })
	void onlyARetailerStartsWithoutSellingToCompanies(String type, boolean sells) {
		assertThat(send(json(CUIT, PEDRO, PASSWORD).replace("RETAILER", type)).status()).isEqualTo(202);

		assertThat(jdbc.queryForMap("SELECT type, sells_to_companies FROM company WHERE cuit = ?", CUIT))
			.isEqualTo(Map.of("type", type, "sells_to_companies", sells));
	}

	@Test
	void keepsNoCompanyWhenItsPersonFails() {
		jdbc.execute("ALTER TABLE app_user ADD CONSTRAINT no_pedro CHECK (email <> 'pedro@prueba.example')");
		try {
			assertThat(register(CUIT, PEDRO, PASSWORD).error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertThat(count("company")).isEqualTo(1);
		}
		finally {
			jdbc.execute("ALTER TABLE app_user DROP CONSTRAINT no_pedro");
		}
	}

	@Test
	void answersTheSameToAConfirmedEmailAndOnlyWarnsItsOwner() {
		var unknown = register(CUIT, PEDRO, PASSWORD);

		var used = register(OTHER_CUIT, EMAIL, "another-password");

		assertThat(used.status()).isEqualTo(unknown.status());
		assertThat(used.response().body()).isEqualTo(unknown.response().body());
		assertThat(count("company")).isEqualTo(2);
		assertThat(count("app_user")).isEqualTo(2);
		assertThat(browser.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		// Anyone can cause this mail, so it repeats nothing of what they wrote.
		assertThat(lastMailTo(EMAIL)).contains("Ya tenés una cuenta").doesNotContain("Pinos", "Pedro", OTHER_CUIT);
	}

	@Test
	void theLastRegistrationReplacesAnUnconfirmedOne() {
		register(CUIT, PEDRO, PASSWORD);
		register(CUIT, PEDRO, "second-password");

		assertThat(register(OTHER_CUIT, PEDRO, "third-password").status()).isEqualTo(202);

		assertThat(registered()).hasSize(1).first().asString().contains(OTHER_CUIT);
		assertThat(count("company")).isEqualTo(2);
		assertThat(browser.signIn(PEDRO, PASSWORD).error()).isEqualTo("401 BAD_CREDENTIALS");
		assertThat(browser.signIn(PEDRO, "third-password").error()).isEqualTo("403 EMAIL_NOT_CONFIRMED");
	}

	// Otherwise registering again would be a way out of the suspension.
	@ParameterizedTest
	@CsvSource({ "30111111118, 409, 1", "30222222229, 202, 2" })
	void neverReplacesASuspendedCompany(String cuit, int status, int mails) {
		register(CUIT, PEDRO, PASSWORD);
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE cuit = ?", CUIT);
		String wholeRows = "SELECT concat(c, u) FROM company c JOIN app_user u ON u.company_id = c.id ORDER BY c.id";
		var before = jdbc.queryForList(wholeRows, String.class);

		var answer = register(cuit, PEDRO, "second-password");

		assertThat(answer.status()).isEqualTo(status);
		assertThat(jdbc.queryForList(wholeRows, String.class)).isEqualTo(before);
		assertThat(count("company")).isEqualTo(2);
		assertThat(mailsTo(PEDRO)).hasSize(mails);
		assertThat(lastMailTo(PEDRO)).startsWith(status == 202 ? "Ya tenés una cuenta" : "Tu código de verificación");
	}

	// If the email were looked at first, a used one would answer 202 and a new one 409.
	@ParameterizedTest
	@ValueSource(strings = { EMAIL, PEDRO, "waiting@prueba.example" })
	void refusesAUsedCuitWithoutTellingIfTheEmailIsUsed(String email) {
		insertCompany("Otra empresa", CUIT);
		register(OTHER_CUIT, "waiting@prueba.example", PASSWORD);

		var answer = register(CUIT, email, PASSWORD);

		assertThat(answer.error()).isEqualTo("409 CUIT_TAKEN");
		assertThat(answer.body()).containsEntry("detail", "Ese CUIT ya está registrado.").containsEntry("data", null);
		assertThat(count("company")).isEqualTo(3);
		assertThat(count("app_user")).isEqualTo(2);
	}

	@Test
	void refusesTheCuitOfSomeoneElseWhoHasNotConfirmed() {
		register(CUIT, PEDRO, PASSWORD);

		assertThat(register(CUIT, "ana@prueba.example", PASSWORD).error()).isEqualTo("409 CUIT_TAKEN");

		assertThat(registered()).hasSize(1).first().asString().contains(PEDRO);
	}

	@ParameterizedTest
	@CsvSource({
			// Same CUIT: the database accepts the first one.
			"30111111118, ana@prueba.example, 202 409",
			// Same email, and the same registration sent twice: the last one replaces the other.
			"30222222229, pedro@prueba.example, 202 202", "30111111118, pedro@prueba.example, 202 202" })
	void keepsOneOfTwoSimultaneousRegistrations(String cuit, String email, String statuses, CapturedOutput output) {
		var answers = overlapping("LOCK TABLE company IN SHARE MODE", () -> register(CUIT, PEDRO, PASSWORD),
				() -> register(cuit, email, PASSWORD));

		assertThat(answers.stream().map(Answer::status).sorted().map(String::valueOf)).containsExactly(statuses.split(" "));
		assertThat(count("company")).isEqualTo(2);
		assertThat(registered()).hasSize(1);
		// The refused one must not say that it was stored.
		assertThat(output.getAll().split("Company registered", -1)).hasSameSizeAs(statuses.split("202", -1));
	}

	@Test
	void keepsOneOfTwoSimultaneousReplacements() {
		register(CUIT, PEDRO, PASSWORD);

		var answers = overlapping("SELECT id FROM app_user FOR UPDATE", () -> register(CUIT, PEDRO, PASSWORD),
				() -> register(CUIT, PEDRO, PASSWORD));

		assertThat(answers).extracting(Answer::status).containsExactly(202, 202);
		assertThat(count("company")).isEqualTo(2);
		assertThat(registered()).hasSize(1);
	}

	// Without locking the row, the registration would still see it unconfirmed and delete it.
	@Test
	void keepsAnAccountConfirmedWhileAnotherRegistrationWaits() {
		register(CUIT, PEDRO, PASSWORD);
		String account = "SELECT id || ' ' || password_hash FROM app_user WHERE email = '" + PEDRO + "'";
		String before = jdbc.queryForObject(account, String.class);

		var answers = overlapping("UPDATE app_user SET email_confirmed_at = now() WHERE email = '" + PEDRO + "'",
				() -> register(OTHER_CUIT, PEDRO, "second-password"));

		assertThat(answers.getFirst().status()).isEqualTo(202);
		assertThat(jdbc.queryForObject(account, String.class)).isEqualTo(before);
		assertThat(registered()).hasSize(1).first().asString().contains(CUIT).endsWith("|confirmed");
		assertThat(count("company")).isEqualTo(2);
		assertThat(lastMailTo(PEDRO)).startsWith("Ya tenés una cuenta");
	}

	// A quick answer would tell that nothing was stored, and a slow transaction would hold a connection.
	@Test
	void alwaysHashesThePasswordAndNeverInsideATransaction() {
		List<Boolean> insideATransaction = new ArrayList<>();
		doAnswer(call -> {
			insideATransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
			return call.callRealMethod();
		}).when(passwords).encode(any());

		register(CUIT, PEDRO, PASSWORD);
		register(OTHER_CUIT, EMAIL, PASSWORD);
		register(CUIT, "ana@prueba.example", PASSWORD);

		assertThat(insideATransaction).containsExactly(false, false, false);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
			company.cuit    | "30111111118"          | "30111111119"
			company.cuit    | "30111111118"          | "3011111111"
			company.cuit    | "30111111118"          | "30-11111111-8"
			company.cuit    | "30111111118"          | "3033333333X"
			company.cuit    | "30111111118"          | " "
			company.name    | " Kiosco Los Pinos "   | " "
			company.name    | " Kiosco Los Pinos "   | "Los\\nPinos"
			company.type    | "RETAILER"             | null
			person.name     | "Pedro Prueba"         | null
			person.name     | "Pedro Prueba"         | "Pedro\\u202e"
			person.email    | "pedro@prueba.example" | null
			person.email    | "pedro@prueba.example" | "peña@prueba.example"
			person.email    | "pedro@prueba.example" | "pedro"
			person.email    | "pedro@prueba.example" | "pedro@prueba.example,ana@prueba.example"
			person.phone    | "+5493510000000"       | null
			person.phone    | "+5493510000000"       | "351casa0000"
			person.phone    | "+5493510000000"       | "351+0000000"
			person.phone    | "+5493510000000"       | "1234567"
			person.phone    | "+5493510000000"       | "+12345678901234567890"
			person.password | "correct-password-1"   | null
			person.password | "correct-password-1"   | "eleven-char"
			person.password | "correct-password-1"   | "ááááááááááááááááááááááááááááááááááááa"
			""")
	void namesTheWrongField(String field, String right, String wrong) {
		assertWrongField(field, json(CUIT, PEDRO, PASSWORD).replace(right, wrong));
	}

	@Test
	void rejectsNamesThatDoNotFitAndAMissingHalf() {
		assertWrongField("company.name", json(CUIT, PEDRO, PASSWORD).replace(" Kiosco Los Pinos ", "x".repeat(121)));
		assertWrongField("person.name", json(CUIT, PEDRO, PASSWORD).replace("Pedro Prueba", "x".repeat(121)));
		assertWrongField("person.email", json(CUIT, "p@" + "x".repeat(253), PASSWORD));
		assertWrongField("person", "{\"company\":{\"name\":\"Kiosco\",\"cuit\":\"30111111118\",\"type\":\"RETAILER\"}}");
	}

	@ParameterizedTest
	// The second one has a sum that leaves 11, which is written as 0.
	@ValueSource(strings = { "30222222229", "30444444440" })
	void acceptsTheLongestValues(String cuit) {
		String email = "p".repeat(63) + "@" + ("x".repeat(60) + ".").repeat(3) + "example";
		String password = "á".repeat(36);

		var answer = send(json(cuit, email, password).replace(" Kiosco Los Pinos ", "x".repeat(120))
			.replace("Pedro Prueba", "y".repeat(120)).replace("+5493510000000", "+1234567890123456789"));

		assertThat(answer.status()).isEqualTo(202);
		assertThat(browser.signIn(email, password).error()).isEqualTo("403 EMAIL_NOT_CONFIRMED");
	}

	@Test
	void ignoresTheDataThatTheScreenCannotDecide() {
		String extra = "{\"role\":\"PLATFORM_ADMIN\",\"companyId\":" + companyId
				+ ",\"sellsToCompanies\":true,\"delivers\":true,\"emailConfirmedAt\":\"2026-01-01T00:00:00Z\",";

		assertThat(send(json(CUIT, PEDRO, PASSWORD).replace("{", extra)).status()).isEqualTo(202);

		assertThat(registered()).hasSize(1).first().asString().contains("|RETAILER|f|f|").endsWith("|ADMIN|t|unconfirmed");
	}

	@Test
	void opensOnlyTheTwoOperationsAndAsksForTheCsrfToken() {
		assertThat(browser.sendWithoutCsrf("POST", REGISTRATIONS, json(CUIT, PEDRO, PASSWORD)).error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(browser.get(REGISTRATIONS).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.send("POST", REGISTRATIONS + "/", "{}").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("POST", CONFIRMATIONS, confirmation(PEDRO, "123456", PASSWORD)).error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(browser.get(CONFIRMATIONS).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(registered()).isEmpty();
	}

	@Test
	void registersConfirmsAndSignsInAsAdministrator() {
		assertThat(register(CUIT, PEDRO, PASSWORD).status()).isEqualTo(202);
		assertThat(browser.signIn(PEDRO, PASSWORD).error()).isEqualTo("403 EMAIL_NOT_CONFIRMED");
		assertThat(lastMailTo(PEDRO)).startsWith("Tu código de verificación").doesNotContain("Pinos", "Pedro", CUIT);

		var answer = confirm(" PEDRO@prueba.example ", codeSentTo(PEDRO), PASSWORD);

		assertThat(answer.status()).isEqualTo(204);
		assertThat(jdbc.queryForObject("SELECT email_confirmed_at FROM app_user WHERE email = ?", Timestamp.class, PEDRO)
			.toInstant()).isEqualTo(clock.instant());
		assertThat(browser.signIn(PEDRO, PASSWORD).body()).isEqualTo(Map.of("name", "Pedro Prueba", "role", "ADMIN",
				"company", "Kiosco Los Pinos", "sellsToCompanies", false));
	}

	@Test
	void theCodeOfAReplacedRegistrationIsUseless() {
		register(CUIT, PEDRO, PASSWORD);
		String oldCode = codeSentTo(PEDRO);
		register(CUIT, PEDRO, PASSWORD);

		assertNotConfirmed(PEDRO, oldCode, PASSWORD);

		assertThat(confirm(PEDRO, codeSentTo(PEDRO), PASSWORD).status()).isEqualTo(204);
	}

	// Somebody registers with the email of Pedro and waits for him to confirm it.
	@Test
	void nobodyActivatesAnAccountWithThePasswordOfSomeoneElse() {
		register(CUIT, PEDRO, "password-of-the-attacker");

		assertNotConfirmed(PEDRO, codeSentTo(PEDRO), PASSWORD);

		register(CUIT, PEDRO, PASSWORD);
		assertThat(confirm(PEDRO, codeSentTo(PEDRO), PASSWORD).status()).isEqualTo(204);
		assertThat(browser.signIn(PEDRO, "password-of-the-attacker").error()).isEqualTo("401 BAD_CREDENTIALS");
	}

	@Test
	void theCodeExpiresAfterFiveMinutes() {
		register(CUIT, PEDRO, PASSWORD);
		register(OTHER_CUIT, "ana@prueba.example", PASSWORD);

		clock.advance(Duration.ofMinutes(5).minusSeconds(1));
		assertThat(confirm("ana@prueba.example", codeSentTo("ana@prueba.example"), PASSWORD).status()).isEqualTo(204);
		clock.advance(Duration.ofSeconds(1));
		assertNotConfirmed(PEDRO, codeSentTo(PEDRO), PASSWORD);
	}

	@Test
	void theCodeWorksOnce() {
		register(CUIT, PEDRO, PASSWORD);
		String code = codeSentTo(PEDRO);
		confirm(PEDRO, code, PASSWORD);

		assertThat(confirm(PEDRO, code, PASSWORD).error()).isEqualTo("401 INVALID_CODE");
	}

	// A wrong password also spends an attempt: whoever reads the mail cannot try many of them.
	@ParameterizedTest
	@CsvSource({ "4, 204", "5, 401" })
	void acceptsFiveAttempts(int failures, int status) {
		register(CUIT, PEDRO, PASSWORD);
		String code = codeSentTo(PEDRO);
		assertNotConfirmed(PEDRO, code, "wrong-password");
		for (int failure = 2; failure <= failures; failure++) {
			assertNotConfirmed(PEDRO, wrong(code), PASSWORD);
		}

		assertThat(confirm(PEDRO, code, PASSWORD).status()).isEqualTo(status);
	}

	// Both have already compared the password when the first one uses the code.
	@Test
	void onlyOneOfTwoSimultaneousConfirmationsUsesTheCode() {
		register(CUIT, PEDRO, PASSWORD);
		String code = codeSentTo(PEDRO);
		var bothComparing = new CyclicBarrier(2);
		whenMatching(() -> bothComparing.await(10, TimeUnit.SECONDS));

		var answers = Stream.<Supplier<Answer>>of(() -> confirm(PEDRO, code, PASSWORD), () -> confirm(PEDRO, code, PASSWORD))
			.map(CompletableFuture::supplyAsync).toList().stream().map(CompletableFuture::join).toList();

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 401);
	}

	// The registration replaces the account after the sign in found it and before it decides.
	@ParameterizedTest
	@ValueSource(strings = { PASSWORD, "wrong-password" })
	void signingInToAnAccountReplacedMeanwhileAnswersLikeAnUnknownEmail(String password) {
		register(CUIT, PEDRO, PASSWORD);
		var visitor = new Browser(port);
		var unknown = new HashMap<>(visitor.signIn("nobody@prueba.example", password).body());
		List<Integer> replacements = new ArrayList<>();
		whenMatching(() -> replacements.add(register(CUIT, PEDRO, "second-password").status()));

		var answer = visitor.signIn(PEDRO, password);

		assertThat(replacements).containsExactly(202);
		assertThat(answer.error()).isEqualTo("401 BAD_CREDENTIALS");
		unknown.remove("traceId");
		assertThat(answer.body()).containsAllEntriesOf(unknown).hasSize(unknown.size() + 1);
		assertThat(visitor.cookie("JSESSIONID")).isNull();
		assertThat(jdbc.queryForObject("SELECT failed_attempts FROM app_user WHERE email = ?", Integer.class, PEDRO)).isZero();
	}

	@Test
	void doesNotConfirmARegistrationThatWasReplacedMeanwhile() {
		register(CUIT, PEDRO, PASSWORD);
		String code = codeSentTo(PEDRO);

		// Deletes the row that the confirmation found, after it used the code.
		var answers = overlapping("DELETE FROM app_user WHERE email = '" + PEDRO + "'", () -> confirm(PEDRO, code, PASSWORD));

		assertThat(answers.getFirst().error()).isEqualTo("401 INVALID_CODE");
	}

	@Test
	void answersTheSameToEveryWrongConfirmation() {
		register(CUIT, PEDRO, PASSWORD);
		String code = codeSentTo(PEDRO);

		var bodies = Stream.of(confirm("nobody@prueba.example", code, PASSWORD), confirm(PEDRO, wrong(code), PASSWORD),
				confirm(PEDRO, code, "wrong-password"), confirm(EMAIL, code, PASSWORD)).map(answer -> {
					var body = new HashMap<>(answer.body());
					assertThat(body.remove("traceId")).isNotNull();
					return body;
				}).toList();

		assertThat(bodies.getFirst()).containsEntry("status", 401).containsEntry("code", "INVALID_CODE");
		assertThat(bodies).allMatch(bodies.getFirst()::equals);
	}

	// Without the comparison, a quick answer would tell that the email has no account.
	@Test
	void alwaysComparesThePasswordAndNeverInsideATransaction() {
		register(CUIT, PEDRO, PASSWORD);
		List<Boolean> insideATransaction = new ArrayList<>();
		whenMatching(() -> insideATransaction.add(TransactionSynchronizationManager.isActualTransactionActive()));

		confirm("nobody@prueba.example", "000000", PASSWORD);
		confirm(PEDRO, codeSentTo(PEDRO), PASSWORD);

		assertThat(insideATransaction).containsExactly(false, false);
	}

	@Test
	void keepsTheAccountWhenTheMailFailsAndRegisteringAgainWorks() {
		mailServerFails(100);
		try {
			assertThat(register(CUIT, PEDRO, PASSWORD).error()).isEqualTo("503 MAIL_UNAVAILABLE");
		}
		finally {
			mailServerFails(0);
		}
		assertThat(registered()).hasSize(1);

		assertThat(register(CUIT, PEDRO, PASSWORD).status()).isEqualTo(202);

		assertThat(registered()).hasSize(1);
		assertThat(confirm(PEDRO, codeSentTo(PEDRO), PASSWORD).status()).isEqualTo(204);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			email    | "pedro@prueba.example" | "peña@prueba.example"
			email    | "pedro@prueba.example" | null
			code     | "123456"               | "12345"
			code     | "123456"               | "12345a"
			code     | "123456"               | " "
			password | "correct-password-1"   | " "
			""")
	void namesTheWrongFieldOfAConfirmation(String field, String right, String wrong) {
		var answer = browser.send("POST", CONFIRMATIONS, confirmation(PEDRO, "123456", PASSWORD).replace(right, wrong));

		assertWrongField(field, answer);
	}

	@Test
	void neverShowsTheCodeThePasswordOrTheEmail(CapturedOutput output) {
		var answers = new ArrayList<Answer>();
		answers.add(register(CUIT, PEDRO, PASSWORD));
		String code = codeSentTo(PEDRO);
		answers.add(register(CUIT, "ana@prueba.example", PASSWORD));
		answers.add(register(OTHER_CUIT, EMAIL, PASSWORD));
		answers.add(register("30111111119", PEDRO, "eleven-char"));
		answers.add(confirm(PEDRO, wrong(code), PASSWORD));
		answers.add(confirm(PEDRO, code, "wrong-password"));
		answers.add(confirm(PEDRO, code, PASSWORD));
		mailServerFails(100);
		try {
			answers.add(register(OTHER_CUIT, "ana@prueba.example", PASSWORD));
		}
		finally {
			mailServerFails(0);
		}

		assertThat(answers).extracting(Answer::status).containsExactly(202, 409, 202, 400, 401, 401, 204, 503);
		String[] secrets = { code, wrong(code), PASSWORD, "wrong-password", "eleven-char", PEDRO, EMAIL, "ana@prueba.example" };
		assertThat(output).contains("Company registered. userId=", "Email confirmed. userId=").doesNotContain(secrets);
		assertThat(answers).allSatisfy(answer -> assertThat(answer.response().body()).doesNotContain(secrets));
	}

	private Answer register(String cuit, String email, String password) {
		return send(json(cuit, email, password));
	}

	private Answer send(String json) {
		return browser.send("POST", REGISTRATIONS, json);
	}

	private static String json(String cuit, String email, String password) {
		return """
				{"company":{"name":" Kiosco Los Pinos ","cuit":"%s","type":"RETAILER"},
				"person":{"name":"Pedro Prueba","email":"%s","phone":"+5493510000000","password":"%s"}}"""
			.formatted(cuit, email, password);
	}

	private Answer confirm(String email, String code, String password) {
		return browser.send("POST", CONFIRMATIONS, confirmation(email, code, password));
	}

	private static String confirmation(String email, String code, String password) {
		return "{\"email\":\"%s\",\"code\":\"%s\",\"password\":\"%s\"}".formatted(email, code, password);
	}

	private void assertNotConfirmed(String email, String code, String password) {
		assertThat(confirm(email, code, password).error()).isEqualTo("401 INVALID_CODE");
		assertThat(registered()).allMatch(row -> !row.contains(email) || row.endsWith("|unconfirmed"));
	}

	/** Another code of six digits. */
	private static String wrong(String code) {
		return (code.startsWith("9") ? "0" : "9") + code.substring(1);
	}

	private void whenMatching(Callable<?> action) {
		doAnswer(call -> {
			action.call();
			return call.callRealMethod();
		}).when(passwords).matches(any(), any());
	}

	private void assertWrongField(String field, String json) {
		assertWrongField(field, send(json));
	}

	private void assertWrongField(String field, Answer answer) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asInstanceOf(LIST).isNotEmpty()
			.allSatisfy(error -> assertThat(new HashMap<>((Map<?, ?>) error).get("field")).isEqualTo(field));
		assertThat(registered()).isEmpty();
	}

	/** What the registrations stored, without the company that every test starts with. */
	private List<String> registered() {
		return jdbc.queryForList("""
				SELECT concat_ws('|', c.name, c.cuit, c.type, c.sells_to_companies, c.delivers, u.name, u.email, u.phone,
				  u.role, u.active, CASE WHEN u.email_confirmed_at IS NULL THEN 'unconfirmed' ELSE 'confirmed' END)
				FROM company c JOIN app_user u ON u.company_id = c.id WHERE c.id <> ?
				""", String.class, companyId);
	}

	private int count(String table) {
		return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
	}

	private void mailServerFails(int probability) {
		mailpit.put().uri("/chaos").contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("Sender", Map.of("ErrorCode", 451, "Probability", probability))).retrieve().toBodilessEntity();
	}

	private String codeSentTo(String email) {
		var code = Pattern.compile("\\b[0-9]{6}\\b").matcher(lastMailTo(email));
		assertThat(code.find()).as("a code of six digits").isTrue();
		return code.group();
	}

	/** Subject and text of the newest one. */
	private String lastMailTo(String email) {
		var messages = mailsTo(email);
		assertThat(messages).as("mails to " + email).isNotEmpty();
		var mail = mailpit.get().uri("/message/" + messages.getFirst().get("ID")).retrieve().body(Map.class);
		return mail.get("Subject") + "\n" + mail.get("Text");
	}

	/** The newest one goes first. */
	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> mailsTo(String email) {
		var found = mailpit.get().uri("/search?query={query}", "to:\"" + email + "\"").retrieve().body(Map.class);
		return (List<Map<String, Object>>) found.get("messages");
	}

}
