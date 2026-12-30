package com.stockempresas.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collection;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser.Answer;

/** The traces the application records, kept in memory instead of being sent to Grafana. */
@Import(TracingTest.Spans.class)
@TestPropertySource(properties = "app.rate-limit.per-person.requests=2")
class TracingTest extends AbstractApiTest {

	private static final String SESSION = "/api/v1/session";

	private static final String CHOSEN_TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";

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
