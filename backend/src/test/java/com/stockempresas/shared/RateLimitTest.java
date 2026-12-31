package com.stockempresas.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.AbstractApiTest.MovableClock;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;
import com.stockempresas.mail.Mailer;
import com.stockempresas.shared.RateLimitCounter.Refusal;
import com.stockempresas.shared.RateLimitProperties.Limit;

class RateLimitTest {

	private static final String SESSION = "/api/v1/session";

	private static final AtomicInteger UNKNOWN_EMAILS = new AtomicInteger();

	/** Another email each time: the wait of one that failed too often would also answer 429. */
	private static String wrongCredentials() {
		return credentials("unknown" + UNKNOWN_EMAILS.incrementAndGet() + "@prueba.example", "wrong");
	}

	private static String credentials(String email, String password) {
		return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
	}

	private static long retryAfter(Answer answer) {
		return Long.parseLong(answer.response().headers().firstValue("Retry-After").orElseThrow());
	}

	@Nested
	class Counter {

		private final Limit twoPerMinute = new Limit(2, Duration.ofMinutes(1));

		private final MovableClock time = new MovableClock();

		private final RateLimitCounter counter = new RateLimitCounter(time);

		@Test
		void refusesUntilTheWindowEndsWithoutStretchingIt() {
			assertThat(counter.take("ana", twoPerMinute)).isEmpty();
			time.advance(Duration.ofSeconds(20));
			assertThat(counter.take("ana", twoPerMinute)).isEmpty();

			assertThat(counter.take("ana", twoPerMinute)).contains(new Refusal(Duration.ofSeconds(40), true));
			time.advance(Duration.ofSeconds(39));
			assertThat(counter.take("ana", twoPerMinute)).contains(new Refusal(Duration.ofSeconds(1), false));
			assertThat(counter.take("leo", twoPerMinute)).isEmpty();
			time.advance(Duration.ofSeconds(1));

			assertThat(counter.take("ana", twoPerMinute)).isEmpty();
		}

		// The counter asks for the time once it is inside: the two would meet there if the second one could come in.
		@Test
		void checksAndCountsInOneStep() {
			var bothReady = new CyclicBarrier(2);
			var bothInside = new CyclicBarrier(2);
			var met = new AtomicBoolean();
			var counting = new RateLimitCounter(new MovableClock() {
				@Override
				public Instant instant() {
					try {
						bothInside.await(2, TimeUnit.SECONDS);
						met.set(true);
					}
					catch (TimeoutException | BrokenBarrierException | InterruptedException ex) {
						// Nobody else could come in.
					}
					return super.instant();
				}
			});
			var onlyOne = new Limit(1, Duration.ofMinutes(1));
			Supplier<Boolean> passes = () -> {
				try {
					bothReady.await(20, TimeUnit.SECONDS);
					return counting.take("ana", onlyOne).isEmpty();
				}
				catch (TimeoutException | BrokenBarrierException | InterruptedException ex) {
					throw new IllegalStateException(ex);
				}
			};

			var passed = Stream.of(passes, passes).map(CompletableFuture::supplyAsync).toList().stream()
				.map(CompletableFuture::join).toList();

			assertThat(met).as("both were inside at once").isFalse();
			assertThat(passed).containsExactlyInAnyOrder(true, false);
		}

		// Going through every address on each request would make everybody wait for the lock.
		@Test
		void forgetsTheExpiredWindowsOnlyOnceAMinute() {
			var short1 = new Limit(1, Duration.ofSeconds(10));
			counter.take("ana", short1);
			time.advance(Duration.ofSeconds(30));
			counter.take("leo", short1);

			assertThat(counter).extracting("windows", MAP).as("the last cleaning was 30 seconds ago")
				.containsOnlyKeys("ana", "leo");
			time.advance(Duration.ofSeconds(30));
			counter.take("eva", short1);

			assertThat(counter).extracting("windows", MAP).containsOnlyKeys("eva");
		}

		@Test
		void staysFastWithAHundredThousandAddresses() {
			for (int i = 0; i < 100_000; i++) {
				counter.take("address " + i, twoPerMinute);
			}

			long start = System.nanoTime();
			for (int i = 0; i < 10_000; i++) {
				counter.take("address " + i, twoPerMinute);
			}

			// Going through the whole map on each of them would take far longer than this.
			assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
			time.advance(Duration.ofMinutes(1));
			counter.take("ana", twoPerMinute);
			assertThat(counter).extracting("windows", MAP).containsOnlyKeys("ana");
		}

	}

	/** The numbers of the table, whatever the other tests of the application use. */
	@Target(ElementType.TYPE)
	@Retention(RetentionPolicy.RUNTIME)
	@TestPropertySource(properties = { "app.rate-limit.per-person.requests=100", "app.rate-limit.sign-in.requests=10",
			"app.rate-limit.registration.requests=5", "app.rate-limit.codes.requests=10" })
	@interface RealLimits {
	}

	@Nested
	@RealLimits
	class WithoutAProxy extends AbstractApiTest {

		@MockitoBean
		Mailer mailer;

		// The counters by address live as long as the application: an hour ends every window.
		@BeforeEach
		void startNewWindows() {
			clock.advance(Duration.ofHours(1));
			browser.get(SESSION);
		}

		@Test
		void stopsTheRequestNumber101OfAPersonUntilTheMinuteEnds() {
			Long leo = insertUser(companyId, "leo@prueba.example", "OPERATOR");
			browser.signIn(EMAIL, PASSWORD);
			use(browser, 100);
			String path = "/api/v1/users/" + leo + "/role";
			String role = "{\"role\":\"SUPERVISOR\"}";

			var answer = browser.send("PUT", path, role);

			assertThat(answer.error()).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(retryAfter(answer)).isEqualTo(60);
			assertThat(roleOf(leo)).isEqualTo("OPERATOR");
			// Half a second left is rounded up, and refused requests do not stretch the wait.
			clock.advance(Duration.ofMillis(59_500));
			assertThat(retryAfter(browser.send("PUT", path, role))).isEqualTo(1);
			clock.advance(Duration.ofMillis(500));
			assertThat(browser.send("PUT", path, role).status()).isEqualTo(200);
			assertThat(roleOf(leo)).isEqualTo("SUPERVISOR");
		}

		@Test
		void countsEachPersonApartAndTheTwoSessionsOfOneTogether(CapturedOutput output) {
			insertUser(companyId, "leo@prueba.example", "OPERATOR");
			Long otherCompany = insertCompany("Otra de prueba", "30111111118");
			insertUser(otherCompany, "eva@prueba.example", "ADMIN");
			var phone = signedIn(EMAIL);
			browser.signIn(EMAIL, PASSWORD);
			var colleague = signedIn("leo@prueba.example");
			var stranger = signedIn("eva@prueba.example");

			use(browser, 50);
			use(phone, 50);

			assertThat(browser.get(SESSION).error()).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(phone.get(SESSION).error()).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(colleague.get(SESSION).status()).isEqualTo(200);
			assertThat(stranger.get(SESSION).status()).isEqualTo(200);
			// One line for the person, not one per refused request.
			assertThat(output.getAll()).containsOnlyOnce("Too many requests. userId=" + userId);
		}

		@Test
		void stopsTheSignInNumber11OfAnAddressWithoutCountingAFailure(CapturedOutput output) {
			for (int i = 0; i < 10; i++) {
				assertThat(new Browser(port).signIn("nadie" + i + "@prueba.example", PASSWORD).error())
					.isEqualTo("401 BAD_CREDENTIALS");
			}

			var right = new Browser(port).signIn(EMAIL, PASSWORD);
			var wrong = new Browser(port).signIn(EMAIL, "wrong");

			assertThat(right.error()).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(retryAfter(right)).isEqualTo(60);
			assertThat(wrong.error()).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(jdbc.queryForObject("SELECT failed_attempts FROM app_user WHERE id = ?", Integer.class, userId))
				.isZero();
			assertThat(output.getAll()).containsOnlyOnce("Too many requests. limit=sign-in");
			clock.advance(Duration.ofMinutes(1));
			assertThat(new Browser(port).signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		}

		// Another way of writing the address is the same operation, and so is one with a session already open.
		@Test
		void countsTheSignInHoweverItIsWritten() {
			browser.signIn(EMAIL, PASSWORD);
			for (int i = 0; i < 9; i++) {
				browser.send("POST", "/api/v1/%73ession", wrongCredentials());
			}

			assertThat(browser.send("POST", SESSION, credentials(EMAIL, PASSWORD)).error()).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(browser.send("POST", "/api/v1/%73ession", credentials(EMAIL, PASSWORD)).error())
				.isEqualTo("429 TOO_MANY_REQUESTS");
		}

		@Test
		void stopsTheSixthRegistrationOfAnAddressInAnHour() {
			String[] cuits = { "30111111118", "30222222229", "30444444440", "30555555551", "30666666662" };
			for (int i = 0; i < cuits.length; i++) {
				assertThat(register(cuits[i], "pedro" + i + "@prueba.example").status()).isEqualTo(202);
			}
			clock.advance(Duration.ofMinutes(59));

			var answer = register("30777777773", "sexto@prueba.example");

			assertThat(answer.error()).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(retryAfter(answer)).isEqualTo(60);
			assertThat(jdbc.queryForObject("SELECT count(*) FROM company", Integer.class)).isEqualTo(6);
			clock.advance(Duration.ofMinutes(1));
			assertThat(register("30777777773", "sexto@prueba.example").status()).isEqualTo(202);
		}

		@Test
		void sharesOneLimitAmongCodesAndInvitationsApartFromTheSignIn() {
			var paths = List.of("/api/v1/email-confirmations", "/api/v1/email-confirmations/resend",
					"/api/v1/invitations/check", "/api/v1/invitations/accept", "/api/v1/session/code",
					"/api/v1/session/code/resend", "/api/v1/password-resets", "/api/v1/password-resets/confirmations");
			for (int i = 0; i < 10; i++) {
				assertThat(browser.send("POST", paths.get(i % paths.size()), "{}").status()).isNotEqualTo(429);
			}

			for (String path : paths) {
				assertThat(browser.send("POST", path, "{}").error()).as(path).isEqualTo("429 TOO_MANY_REQUESTS");
			}
			assertThat(browser.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		}

		// With a real code waiting: the right one is refused too, and no more mails leave.
		@Test
		void stopsTheCodeOfTheSignInAndItsResend() {
			jdbc.update("UPDATE app_user SET two_factor = true WHERE id = ?", userId);
			assertThat(browser.signIn(EMAIL, PASSWORD).body()).isEqualTo(Map.of("codeRequired", true));
			var mail = ArgumentCaptor.forClass(String.class);
			verify(mailer).send(eq(EMAIL), any(), mail.capture());
			String code = "{\"code\":\"%s\"}".formatted(mail.getValue().replaceAll("(?s).*?([0-9]{6}).*", "$1"));
			assertThat(browser.send("POST", SESSION + "/code/resend", "").error()).isEqualTo("429 TOO_MANY_REQUESTS");
			for (int i = 0; i < 9; i++) {
				assertThat(browser.send("POST", SESSION + "/code", "{}").error()).isEqualTo("400 VALIDATION_ERROR");
			}

			var refused = browser.send("POST", SESSION + "/code", code);

			assertThat(refused.error()).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(retryAfter(refused)).isEqualTo(60);
			assertThat(browser.get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
			clock.advance(Duration.ofSeconds(59));
			assertThat(browser.send("POST", SESSION + "/code/resend", "").error()).isEqualTo("429 TOO_MANY_REQUESTS");
			verify(mailer).send(any(), any(), any());
			clock.advance(Duration.ofSeconds(1));
			assertThat(browser.send("POST", SESSION + "/code", code).status()).isEqualTo(200);
		}

		@Test
		void ignoresTheHeadersThatClaimAnotherAddress() {
			for (int i = 0; i < 10; i++) {
				signInClaiming("X-Forwarded-For", "203.0.113." + i);
			}

			assertThat(signInClaiming("X-Forwarded-For", "203.0.113.99")).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(signInClaiming("Forwarded", "for=6.6.6.6")).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(signInClaiming("X-Real-IP", "6.6.6.6")).isEqualTo("429 TOO_MANY_REQUESTS");
		}

		@Test
		void letsExactly100OfTwoHundredSimultaneousRequestsPass() throws InterruptedException {
			browser.signIn(EMAIL, PASSWORD);

			List<Integer> statuses;
			try (var threads = Executors.newFixedThreadPool(50)) {
				var requests = Collections.nCopies(200, (Callable<Integer>) () -> browser.get(SESSION).status());
				statuses = threads.invokeAll(requests).stream().map(Future::resultNow).toList();
			}

			assertThat(statuses).filteredOn(status -> status == 200).hasSize(100);
			assertThat(statuses).filteredOn(status -> status == 429).hasSize(100);
		}

		@Test
		void answersTheCommonFormatAndAsksForTheCsrfTokenFirst() {
			browser.signIn(EMAIL, PASSWORD);
			use(browser, 100);

			var answer = browser.send("DELETE", SESSION, "");

			assertThat(answer.status()).isEqualTo(429);
			assertThat(answer.response().headers().firstValue("Content-Type")).hasValue("application/problem+json");
			assertThat(answer.body()).containsEntry("code", "TOO_MANY_REQUESTS").containsEntry("status", 429)
				.containsEntry("detail", "Esperá un momento y probá de nuevo.").containsEntry("instance", SESSION)
				.containsKey("traceId");
			// Reading asks for no token, so it gets the 429. A change without it is refused before that.
			assertThat(browser.sendWithoutCsrf("GET", SESSION, "").error()).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(browser.sendWithoutCsrf("DELETE", SESSION, "").error()).isEqualTo("403 INVALID_CSRF");
			// Who has no session gets the usual 401, and is not counted as this person.
			assertThat(new Browser(port).get(SESSION).error()).isEqualTo("401 SESSION_REQUIRED");
		}

		private Browser signedIn(String email) {
			var other = new Browser(port);
			assertThat(other.signIn(email, PASSWORD).status()).isEqualTo(200);
			return other;
		}

		private void use(Browser who, int requests) {
			for (int i = 0; i < requests; i++) {
				assertThat(who.get(SESSION).status()).isEqualTo(200);
			}
		}

		private String roleOf(Long id) {
			return jdbc.queryForObject("SELECT role FROM app_user WHERE id = ?", String.class, id);
		}

		private Answer register(String cuit, String email) {
			return browser.send("POST", "/api/v1/registrations", """
					{"company":{"name":"Kiosco","cuit":"%s","type":"RETAILER"},
					"person":{"name":"Pedro Prueba","email":"%s","phone":"+5493510000000","password":"%s"}}"""
				.formatted(cuit, email, PASSWORD));
		}

		private String signInClaiming(String header, String value) {
			return browser.sendWithHeader(header, value, "POST", SESSION, wrongCredentials()).error();
		}

	}

	/** The tests reach Tomcat from 127.0.0.1, which it trusts as it trusts the network where nginx runs. */
	@Nested
	@RealLimits
	@TestPropertySource(properties = "server.forward-headers-strategy=native")
	class BehindTheProxy extends AbstractApiTest {

		@BeforeEach
		void startNewWindows() {
			clock.advance(Duration.ofHours(1));
			browser.get(SESSION);
		}

		@Test
		void countsEachAddressThatTheProxySees() {
			for (int i = 0; i < 10; i++) {
				assertThat(signInFrom("203.0.113.7")).isEqualTo("401 BAD_CREDENTIALS");
			}

			assertThat(signInFrom("203.0.113.7")).isEqualTo("429 TOO_MANY_REQUESTS");
			assertThat(signInFrom("198.51.100.4")).isEqualTo("401 BAD_CREDENTIALS");
		}

		// Only the last address that is not of our network counts: what comes before it, anyone can write.
		@Test
		void ignoresTheAddressesInventedInFrontAndTheOtherHeaders() {
			for (int i = 0; i < 10; i++) {
				signInFrom("6.6.6." + i + ", 203.0.113.7");
			}

			assertThat(signInFrom("6.6.6.99, 203.0.113.7")).isEqualTo("429 TOO_MANY_REQUESTS");
			for (var header : Map.of("Forwarded", "for=6.6.6.6", "X-Real-IP", "6.6.6.6").entrySet()) {
				var other = new Browser(port);
				other.get(SESSION);
				for (int i = 0; i < 10; i++) {
					other.send("POST", SESSION, wrongCredentials());
				}
				assertThat(other.sendWithHeader(header.getKey(), header.getValue(), "POST", SESSION, wrongCredentials())
					.error()).as(header.getKey()).isEqualTo("429 TOO_MANY_REQUESTS");
				clock.advance(Duration.ofMinutes(1));
			}
		}

		private String signInFrom(String forwardedFor) {
			return browser.sendWithHeader("X-Forwarded-For", forwardedFor, "POST", SESSION, wrongCredentials()).error();
		}

	}

}
