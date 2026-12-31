package com.stockempresas.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import io.micrometer.registry.otlp.OtlpMeterRegistry;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.exporter.otlp.http.logs.OtlpHttpLogRecordExporter;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.exporter.otlp.trace.OtlpGrpcSpanExporter;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser.Answer;
import com.stockempresas.mail.Mailer;

/** The traces the application records, kept in memory instead of being sent to Grafana. */
@Import(TracingTest.Spans.class)
@TestPropertySource(properties = "app.rate-limit.per-person.requests=2")
class TracingTest extends AbstractApiTest {

	private static final String SESSION = "/api/v1/session";

	private static final String CHOSEN_TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";

	private static final String NEW_CUIT = "30111111118";

	private static final String NEW_EMAIL = "pedro@prueba.example";

	// No test here reads a mailbox: the code is taken from what would be sent.
	@MockitoBean
	private Mailer mailer;

	@Autowired
	private KeptSpans spans;

	@Autowired
	private SdkTracerProvider tracing;

	@Autowired
	private ApplicationContext context;

	@BeforeEach
	void forgetSpans() {
		flush();
		spans.kept.clear();
	}

	// Refused by the permissions, before any controller. By default Spring keeps one trace of ten.
	@Test
	void answersEveryErrorWithTheNumberOfItsOwnKeptTrace() {
		List<Object> answered = IntStream.range(0, 20)
			.mapToObj(i -> browser.get(SESSION).body().get("traceId"))
			.toList();

		assertThat(requestSpans()).extracting(SpanData::getTraceId).containsExactlyInAnyOrderElementsOf(
				answered.stream().map(String.class::cast).toList());
	}

	@Test
	void writesTheSameNumberInTheLogOfAnErrorOfAFilter(CapturedOutput output) {
		assertThat(browser.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		browser.get(SESSION);
		browser.get(SESSION);

		Answer refused = browser.get(SESSION);

		assertThat(refused.error()).isEqualTo("429 TOO_MANY_REQUESTS");
		assertThat(output.toString().lines().filter(line -> line.contains("Too many requests")))
			.singleElement()
			.asString()
			.contains((String) refused.body().get("traceId"));
	}

	// Otherwise anybody could pick the number of another person's trace, or ask not to be recorded.
	@Test
	void ignoresTheTraceThatComesFromOutside() {
		Answer answer = browser.sendWithHeader("traceparent", "00-" + CHOSEN_TRACE + "-00f067aa0ba902b7-00",
				"GET", SESSION, "");

		assertThat(answer.body().get("traceId")).isNotEqualTo(CHOSEN_TRACE);
		assertThat(requestSpans()).singleElement()
			.extracting(SpanData::getTraceId)
			.isEqualTo(answer.body().get("traceId"));
	}

	// Whoever asks writes the address: it could carry the name or the CUIT of somebody.
	@Test
	void keepsTheAddressOfTheOperationInsteadOfTheOneAsked() {
		browser.signIn(EMAIL, PASSWORD);
		forgetSpans();

		browser.get("/api/v1/shipments/987654?q=30712345678");

		assertThat(requestSpans()).singleElement()
			.satisfies(span -> assertThat(span.getAttributes().asMap().values()).map(Object::toString)
				.contains("/api/v1/shipments/{id}"));
		assertThat(written(spans.kept)).doesNotContain("987654", "30712345678");
	}

	@Test
	void keepsNoPasswordsEmailsNorValuesOfTheQueries(CapturedOutput output) {
		assertThat(browser.signIn(EMAIL, "wrong-password-9").status()).isEqualTo(401);
		assertThat(browser.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		browser.get("/api/v1/products");
		flush();

		assertThat(spans.kept).isNotEmpty();
		assertThat(written(spans.kept)).doesNotContain(EMAIL, PASSWORD, "wrong-password-9", HASH);
		assertThat(output).doesNotContain(EMAIL, PASSWORD, "wrong-password-9", HASH);
	}

	@Test
	void keepsTheQueriesWithoutTheirValues() {
		browser.signIn(EMAIL, PASSWORD);
		forgetSpans();

		assertThat(browser.get("/api/v1/products?q=zzzqqq").status()).isEqualTo(200);
		flush();

		assertThat(written(spans.kept)).contains("from product").doesNotContain("zzzqqq");
	}

	@Test
	void keepsNoCodeCuitNorEmailOfARegistration() {
		browser.get(SESSION);
		forgetSpans();

		Answer registered = browser.send("POST", "/api/v1/registrations", registration());
		assertThat(registered.status()).isEqualTo(202);
		var mail = ArgumentCaptor.forClass(String.class);
		verify(mailer).send(eq(NEW_EMAIL), anyString(), mail.capture());
		Matcher code = Pattern.compile("\\b[0-9]{6}\\b").matcher(mail.getValue());
		assertThat(code.find()).isTrue();
		Answer confirmed = browser.send("POST", "/api/v1/email-confirmations",
				"{\"email\":\"%s\",\"code\":\"%s\",\"password\":\"%s\"}".formatted(NEW_EMAIL, code.group(), PASSWORD));
		flush();

		assertThat(confirmed.status()).isEqualTo(204);
		assertThat(written(spans.kept)).contains("/api/v1/registrations", "/api/v1/email-confirmations")
			.doesNotContain(NEW_CUIT, NEW_EMAIL, PASSWORD)
			.doesNotContainPattern("\\b" + code.group() + "\\b");
	}

	// PostgreSQL repeats the values of the row in the detail of the error, and the trace keeps the error.
	@Test
	void keepsNoValuesOfTheRowWhenAQueryFails() {
		// The application remembers for an hour who asked for a mail, and the test above uses the same email.
		clock.advance(Duration.ofHours(1));
		browser.get(SESSION);
		forgetSpans();

		// The CUIT is taken by a company that is not saved yet: the registration does not see it and fails on it.
		var answers = overlapping("""
				INSERT INTO company (name, cuit, type, sells_to_companies)
				VALUES ('Otra', '%s', 'RETAILER', false)""".formatted(NEW_CUIT),
				() -> browser.send("POST", "/api/v1/registrations", registration()));
		flush();

		assertThat(answers.getFirst().error()).isEqualTo("409 CUIT_TAKEN");
		// Only the trace of the request: the queries of this test are traced too, with what they say.
		Object trace = answers.getFirst().body().get("traceId");
		assertThat(written(spans.kept.stream().filter(span -> span.getTraceId().equals(trace)).toList()))
			.contains("company_cuit_key")
			.doesNotContain(NEW_CUIT, NEW_EMAIL);
	}

	@Test
	void givesTheNumberOfItsTraceToARefusedCsrf() {
		Answer refused = browser.sendWithoutCsrf("POST", SESSION, "{}");

		assertThat(refused.error()).isEqualTo("403 INVALID_CSRF");
		assertThat(requestSpans()).singleElement()
			.extracting(SpanData::getTraceId)
			.isEqualTo(refused.body().get("traceId"));
	}

	@Test
	void givesTheNumberOfItsTraceToWhatTheFirewallRejects() {
		Answer rejected = browser.get(SESSION + ";x=1");

		assertThat(rejected.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(requestSpans()).singleElement()
			.extracting(SpanData::getTraceId)
			.isEqualTo(rejected.body().get("traceId"));
	}

	@Test
	void sendsNothingAnywhereWithoutTheProfile() {
		assertThat(context.getBeansOfType(OtlpMeterRegistry.class)).isEmpty();
		assertThat(context.getBeansOfType(OtlpHttpSpanExporter.class)).isEmpty();
		assertThat(context.getBeansOfType(OtlpGrpcSpanExporter.class)).isEmpty();
		assertThat(context.getBeansOfType(OtlpHttpLogRecordExporter.class)).isEmpty();
	}

	@Test
	void showsNothingUnderActuator() {
		assertThat(browser.get("/actuator").error()).isEqualTo("401 SESSION_REQUIRED");
		browser.signIn(EMAIL, PASSWORD);

		assertThat(browser.get("/actuator").error()).isEqualTo("404 NOT_FOUND");
		assertThat(browser.get("/actuator/metrics").error()).isEqualTo("404 NOT_FOUND");
	}

	private static String registration() {
		return """
				{"company":{"name":"Kiosco Los Pinos","cuit":"%s","type":"RETAILER"},
				"person":{"name":"Pedro Prueba","email":"%s","phone":"+5493510000000","password":"%s"}}"""
			.formatted(NEW_CUIT, NEW_EMAIL, PASSWORD);
	}

	/** Everything a span says: its name, its data and its events. */
	private static String written(Collection<SpanData> spans) {
		return spans.stream()
			.map(span -> span.getName() + span.getAttributes() + span.getEvents() + span.getStatus().getDescription())
			.collect(Collectors.joining("\n"));
	}

	private List<SpanData> requestSpans() {
		flush();
		return spans.kept.stream().filter(span -> span.getKind() == SpanKind.SERVER).toList();
	}

	private void flush() {
		tracing.forceFlush().join(10, TimeUnit.SECONDS);
	}

	static class KeptSpans implements SpanExporter {

		private final Queue<SpanData> kept = new ConcurrentLinkedQueue<>();

		@Override
		public CompletableResultCode export(Collection<SpanData> batch) {
			kept.addAll(batch);
			return CompletableResultCode.ofSuccess();
		}

		@Override
		public CompletableResultCode flush() {
			return CompletableResultCode.ofSuccess();
		}

		@Override
		public CompletableResultCode shutdown() {
			return CompletableResultCode.ofSuccess();
		}

	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Spans {

		@Bean
		KeptSpans keptSpans() {
			return new KeptSpans();
		}

	}

}
