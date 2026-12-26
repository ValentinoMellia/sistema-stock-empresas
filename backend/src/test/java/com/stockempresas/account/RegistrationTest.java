package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.stockempresas.Browser.Answer;

@Testcontainers
class RegistrationTest extends AbstractAccountTest {

	private static final String REGISTRATIONS = "/api/v1/registrations";

	private static final String CUIT = "30111111118";

	private static final String OTHER_CUIT = "30222222229";

	private static final String PEDRO = "pedro@prueba.example";

	@Container
	static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.35.1")
		.withExposedPorts(1025, 8025)
		.waitingFor(Wait.forHttp("/readyz").forPort(8025));

	private RestClient mailpit;

	@DynamicPropertySource
	static void mailServer(DynamicPropertyRegistry properties) {
		properties.add("spring.mail.host", MAILPIT::getHost);
		properties.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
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
	void keepsOneOfTwoSimultaneousRegistrations(String cuit, String email, String statuses) {
		var answers = overlapping("LOCK TABLE company IN SHARE MODE", () -> register(CUIT, PEDRO, PASSWORD),
				() -> register(cuit, email, PASSWORD));

		assertThat(answers.stream().map(Answer::status).sorted().map(String::valueOf)).containsExactly(statuses.split(" "));
		assertThat(count("company")).isEqualTo(2);
		assertThat(registered()).hasSize(1);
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
	void opensOnlyTheRegistrationAndAsksForTheCsrfToken() {
		assertThat(browser.sendWithoutCsrf("POST", REGISTRATIONS, json(CUIT, PEDRO, PASSWORD)).error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(browser.get(REGISTRATIONS).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.send("POST", REGISTRATIONS + "/", "{}").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(registered()).isEmpty();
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

	private void assertWrongField(String field, String json) {
		var answer = send(json);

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

	/** Subject and text of the newest one. */
	@SuppressWarnings("unchecked")
	private String lastMailTo(String email) {
		var found = mailpit.get().uri("/search?query={query}", "to:\"" + email + "\"").retrieve().body(Map.class);
		var messages = (List<Map<String, Object>>) found.get("messages");
		assertThat(messages).as("mails to " + email).isNotEmpty();
		var mail = mailpit.get().uri("/message/" + messages.getFirst().get("ID")).retrieve().body(Map.class);
		return mail.get("Subject") + "\n" + mail.get("Text");
	}

}
