package com.stockempresas.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser.Answer;

/** The profile that sends to Grafana, with a server of the test in its place. */
@ActiveProfiles("observability")
class ObservabilityProfileTest extends AbstractApiTest {

	private static final Set<String> RECEIVED = ConcurrentHashMap.newKeySet();

	/** Open until a test closes it: meanwhile the server takes what is sent and does not answer. */
	private static volatile CountDownLatch answering = new CountDownLatch(0);

	private static final HttpServer GRAFANA = startServer();

	@DynamicPropertySource
	static void sendToTheServerOfTheTest(DynamicPropertyRegistry registry) {
		registry.add("OTLP_URL", () -> "http://127.0.0.1:" + GRAFANA.getAddress().getPort());
		registry.add("management.opentelemetry.tracing.export.schedule-delay", () -> "100ms");
		registry.add("management.otlp.metrics.export.step", () -> "1s");
	}

	@Test
	void sendsTheTracesAndTheMetrics() {
		browser.get("/api/v1/session");

		waitFor("/v1/traces");
		waitFor("/v1/metrics");
	}

	// The traces are sent apart from the operation, so a Grafana that does not answer does not hold it.
	@Test
	void dispatchesTheSameWhenGrafanaDoesNotAnswer() {
		browser.signIn(EMAIL, PASSWORD);
		Long kiosk = insertCompany("Kiosco La Esquina", "30999999992");
		insertUser(kiosk, "pedro@prueba.example", "ADMIN");
		Long soda = jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock, price)
				VALUES (?, 'SODA', 'Gaseosa', '2000000000015', 100, 1500) RETURNING id
				""", Long.class, companyId);
		var held = new CountDownLatch(1);
		answering = held;
		try {
			long start = System.nanoTime();
			Answer answer = browser.sendWithHeader("Idempotency-Key", "7c1f0b52-6d0e-4d0b-9a55-0c9f5b1c2f11", "POST",
					"/api/v1/shipments",
					"{\"destinationId\":%d,\"lines\":[{\"productId\":%d,\"quantity\":10}]}".formatted(kiosk, soda));

			// Sending a trace gives up after 10 seconds.
			assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
			assertThat(answer.status()).isEqualTo(201);
			assertThat(jdbc.queryForObject("SELECT stock FROM product WHERE id = ?", Integer.class, soda)).isEqualTo(90);
		}
		finally {
			held.countDown();
		}
	}

	private static void waitFor(String path) {
		long limit = System.nanoTime() + Duration.ofSeconds(20).toNanos();
		while (!RECEIVED.contains(path)) {
			assertThat(System.nanoTime()).as("%s arrives", path).isLessThan(limit);
			Thread.onSpinWait();
		}
	}

	private static HttpServer startServer() {
		try {
			var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.setExecutor(Executors.newCachedThreadPool(task -> {
				var thread = new Thread(task);
				thread.setDaemon(true);
				return thread;
			}));
			server.createContext("/", exchange -> {
				exchange.getRequestBody().readAllBytes();
				RECEIVED.add(exchange.getRequestURI().getPath());
				try {
					answering.await();
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
				exchange.sendResponseHeaders(200, -1);
				exchange.close();
			});
			server.start();
			return server;
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

}
