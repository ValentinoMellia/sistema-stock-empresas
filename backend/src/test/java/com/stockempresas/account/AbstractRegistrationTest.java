package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;
import com.stockempresas.mail.Mailer;

/** Registers and confirms against a real mail server. */
abstract class AbstractRegistrationTest extends AbstractAccountTest {

	static final String REGISTRATIONS = "/api/v1/registrations";

	static final String CONFIRMATIONS = "/api/v1/email-confirmations";

	static final String CUIT = "30111111118";

	static final String OTHER_CUIT = "30222222229";

	static final String PEDRO = "pedro@prueba.example";

	static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.35.1")
		.withExposedPorts(1025, 8025)
		.withEnv("MP_ENABLE_CHAOS", "true")
		.waitingFor(Wait.forHttp("/readyz").forPort(8025));

	@MockitoSpyBean
	Mailer mailer;

	private RestClient mailpit;

	@DynamicPropertySource
	static void mailServer(DynamicPropertyRegistry properties) {
		// Never stopped by hand: the classes share one context, which keeps the port of this container.
		MAILPIT.start();
		properties.add("spring.mail.host", MAILPIT::getHost);
		properties.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
		// The failures of one test must not open the circuit breaker for the next ones.
		properties.add("app.mail.window-size", () -> 1000);
	}

	@BeforeEach
	void startWithAnEmptyInboxAndWithoutPreviousRequests() {
		// The application remembers for an hour who asked for mails, and the tests repeat the emails.
		clock.advance(Duration.ofHours(1));
		mailpit = RestClient.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + "/api/v1");
		mailpit.delete().uri("/messages").retrieve().toBodilessEntity();
		browser.get("/api/v1/session");
	}

	Answer register(String cuit, String email, String password) {
		return send(json(cuit, email, password));
	}

	Answer send(String json) {
		return browser.send("POST", REGISTRATIONS, json);
	}

	static String json(String cuit, String email, String password) {
		return """
				{"company":{"name":" Kiosco Los Pinos ","cuit":"%s","type":"RETAILER"},
				"person":{"name":"Pedro Prueba","email":"%s","phone":"+5493510000000","password":"%s"}}"""
			.formatted(cuit, email, password);
	}

	Answer confirm(String email, String code, String password) {
		return browser.send("POST", CONFIRMATIONS, confirmation(email, code, password));
	}

	static String confirmation(String email, String code, String password) {
		return "{\"email\":\"%s\",\"code\":\"%s\",\"password\":\"%s\"}".formatted(email, code, password);
	}

	/** Signs in first, so the suspension is the only thing that waits for the locks of a test. */
	Supplier<Answer> suspensionOf(String cuit) {
		insertUser(null, "sol@prueba.example", "PLATFORM_ADMIN");
		var sol = new Browser(port);
		assertThat(sol.signIn("sol@prueba.example", PASSWORD).status()).isEqualTo(200);
		Long company = jdbc.queryForObject("SELECT id FROM company WHERE cuit = ?", Long.class, cuit);
		return () -> sol.send("POST", "/api/v1/platform/companies/" + company + "/suspend",
				"{\"reason\":\"Falta de pago\"}");
	}

	/** What the registrations stored, without the company that every test starts with. */
	List<String> registered() {
		return jdbc.queryForList("""
				SELECT concat_ws('|', c.name, c.cuit, c.type, c.sells_to_companies, c.delivers, u.name, u.email, u.phone,
				  u.role, u.active, CASE WHEN u.email_confirmed_at IS NULL THEN 'unconfirmed' ELSE 'confirmed' END)
				FROM company c JOIN app_user u ON u.company_id = c.id WHERE c.id <> ?
				""", String.class, companyId);
	}

	int count(String table) {
		return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
	}

	void mailServerFails(int probability) {
		mailpit.put().uri("/chaos").contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("Sender", Map.of("ErrorCode", 451, "Probability", probability))).retrieve().toBodilessEntity();
	}

	String codeSentTo(String email) {
		var code = Pattern.compile("\\b[0-9]{6}\\b").matcher(lastMailTo(email));
		assertThat(code.find()).as("a code of six digits").isTrue();
		return code.group();
	}

	/** Subject and text of the newest one. */
	String lastMailTo(String email) {
		var messages = mailsTo(email);
		assertThat(messages).as("mails to " + email).isNotEmpty();
		var mail = mailpit.get().uri("/message/" + messages.getFirst().get("ID")).retrieve().body(Map.class);
		return mail.get("Subject") + "\n" + mail.get("Text");
	}

	/** The newest one goes first. */
	@SuppressWarnings("unchecked")
	List<Map<String, Object>> mailsTo(String email) {
		var found = mailpit.get().uri("/search?query={query}", "to:\"" + email + "\"").retrieve().body(Map.class);
		return (List<Map<String, Object>>) found.get("messages");
	}

}
