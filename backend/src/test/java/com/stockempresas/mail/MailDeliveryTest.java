package com.stockempresas.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import com.stockempresas.shared.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class MailDeliveryTest {

	@Container
	static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.35.1")
		.withExposedPorts(1025, 8025)
		.waitingFor(Wait.forHttp("/readyz").forPort(8025));

	private RestClient mailpit;

	@BeforeEach
	void emptyTheInbox() {
		mailpit = RestClient.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + "/api/v1");
		mailpit.delete().uri("/messages").retrieve().toBodilessEntity();
	}

	@Test
	void deliversTheRecipientTheSubjectAndTheTextWithAccents() {
		send("kiosco@prueba.example", "Tu código de confirmación", "Ingresá este código: 481920. ¡Gracias, señor!");

		var mail = onlyMessage();
		assertThat(addresses(mail, "To")).containsExactly("kiosco@prueba.example");
		assertThat(mail).containsEntry("Subject", "Tu código de confirmación");
		assertThat(((String) mail.get("Text")).strip()).isEqualTo("Ingresá este código: 481920. ¡Gracias, señor!");
		assertThat((String) mail.get("HTML")).isEmpty();
	}

	@Test
	void aLineBreakInTheSubjectDoesNotAddHeaders() {
		for (String lineBreak : List.of("\r\n", "\n", "\r", "\r\n\r\n")) {
			emptyTheInbox();

			send("kiosco@prueba.example", "Hola" + lineBreak + "Bcc: intruso@prueba.example", "Texto");

			var mail = onlyMessage();
			assertThat(headers(mail)).doesNotContainKey("Bcc");
			assertThat(addresses(mail, "Bcc")).isEmpty();
			assertThat((String) mail.get("Subject")).startsWith("Hola").endsWith("Bcc: intruso@prueba.example");
			assertThat(((String) mail.get("Text")).strip()).isEqualTo("Texto");
		}
	}

	@Test
	void aLineBreakInTheRecipientIsRejectedAndNothingIsSent() {
		for (String recipient : List.of("kiosco@prueba.example\r\nBcc: intruso@prueba.example",
				"kiosco@prueba.example\nX-Injected: yes", "kiosco@prueba.example\r\n")) {
			assertThatThrownBy(() -> send(recipient, "Asunto", "Texto")).isInstanceOf(BusinessException.class);
		}

		assertThat((List<?>) get("/messages").get("messages")).isEmpty();
	}

	private void send(String recipient, String subject, String text) {
		Mailers.against(MAILPIT.getMappedPort(1025))
			// On a busy machine a mail accepted after 2 seconds would be sent again, and these tests count the mails.
			.withPropertyValues("spring.mail.host=" + MAILPIT.getHost(),
					"spring.mail.properties.mail.smtp.timeout=30000")
			.run(context -> context.getBean(Mailer.class).send(recipient, subject, text));
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> onlyMessage() {
		var messages = (List<Map<String, Object>>) get("/messages").get("messages");
		assertThat(messages).hasSize(1);
		return get("/message/" + messages.get(0).get("ID"));
	}

	private Map<String, Object> headers(Map<String, Object> mail) {
		return get("/message/" + mail.get("ID") + "/headers");
	}

	@SuppressWarnings("unchecked")
	private static List<Object> addresses(Map<String, Object> mail, String field) {
		var people = (List<Map<String, Object>>) mail.get(field);
		return people == null ? List.of() : people.stream().map(person -> person.get("Address")).toList();
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> get(String uri) {
		return mailpit.get().uri(uri).retrieve().body(Map.class);
	}

}
