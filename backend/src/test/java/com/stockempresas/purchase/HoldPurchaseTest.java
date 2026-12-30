package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Lucía accepted the 10 sodas and the 5 packs of chips of Pedro, and stops the purchase so he can correct it. */
class HoldPurchaseTest extends AbstractAnswerTest {

	@BeforeEach
	void acceptThePurchase() {
		jdbc.update("UPDATE product SET barcode = '2000000000039' WHERE id = ?", chips);
		assertThat(accept(0).status()).isEqualTo(200);
		assertProducts(RESERVED);
	}

	@Test
	void givesBackWhatWasReservedAndForgetsWhatWasAccepted() {
		var answer = hold(1, "  " + REASON + "  ");

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(browser.get(PURCHASES + "/" + purchase).body())
			.containsEntry("status", "ON_HOLD")
			.containsEntry("version", 2)
			.containsEntry("total", 18500.0)
			.containsEntry("actions", List.of("cancel"));
		assertThat(list(answer.body(), "lines"))
			.extracting(line -> join(line.get("acceptedQuantity"), line.get("stock"), line.get("available")))
			.containsExactly("null|300|300", "null|50|50");
		for (Browser person : List.of(pedro, browser)) {
			assertThat(list(person.get(PURCHASES + "/" + purchase).body(), "events").getLast())
				.containsEntry("type", "PUT_ON_HOLD")
				.containsEntry("user", "Lucía Prueba")
				.containsEntry("reason", REASON);
		}
		assertOnHold();
		assertThat(rows("""
				SELECT concat_ws('|', purchase_id, user_id, reason, created_at = '%s') FROM purchase_event
				WHERE type = 'PUT_ON_HOLD'""".formatted(clock.instant()))).containsExactly(join(purchase, userId, REASON, "t"));
		assertThat(rows("SELECT id::text FROM stock_movement")).isEmpty();
	}

	// What was asked counts again, not the 6 sodas that both agreed on.
	@Test
	void goesBackToWhatWasAskedAfterAnAdjustment() {
		Long adjusted = send(line(soda, 10, "1500.00"), line(chips, 5, "700.00"));
		assertThat(act(browser, adjusted, "adjust", """
				{"version":0,"lines":[{"productId":%d,"quantity":6},{"productId":%d,"quantity":0}]}""".formatted(soda, chips))
			.status()).isEqualTo(200);
		assertThat(act(pedro, adjusted, "confirm-adjustment", version(1)).body()).containsEntry("total", 9000.0);
		assertProducts("SODA|300|16|0,CHIPS|50|5|0");

		assertThat(act(browser, adjusted, "hold", version(2)).body()).containsEntry("total", 18500.0);

		// The other purchase keeps its own.
		assertProducts(RESERVED);
		assertPurchase("ACCEPTED|1");
		assertAccepted("10", "5");
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"version\":1}", "{\"version\":1,\"reason\":null}", "{\"version\":1,\"reason\":\"\"}",
			"{\"version\":1,\"reason\":\"   \"}" })
	void doesNotAskForAReason(String json) {
		var answer = act(browser, purchase, "hold", json);

		assertThat(answer.status()).isEqualTo(200);
		assertThat(list(answer.body(), "events").getLast()).containsEntry("reason", null);
		assertThat(rows("SELECT (reason IS NULL)::text FROM purchase_event WHERE type = 'PUT_ON_HOLD'"))
			.containsExactly("true");
		assertOnHold();
	}

	@Test
	void namesTheWrongField() {
		String before = stored();

		assertRejected(act(browser, purchase, "hold", "{}"), "version");
		assertRejected(hold(1, "nulo\\u0000"), "reason");
		assertRejected(hold(1, "a".repeat(501)), "reason");
		assertThat(stored()).isEqualTo(before);

		assertThat(hold(1, "a".repeat(500)).status()).isEqualTo(200);
		assertOnHold();
	}

	// Who cannot do it does not learn that the other company is suspended.
	@Test
	void letsOnlyTheSupplierStopIt() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var marta = signedIn("marta@prueba.example");
		var platform = signedIn("platform@prueba.example");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		suspend(kiosk);
		String before = stored();

		for (Long number : List.of(purchase, 999_999L)) {
			assertNotFound(act(marta, number, "hold", version(1)));
		}
		assertThat(act(platform, purchase, "hold", version(1)).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(act(visitor, purchase, "hold", version(1)).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("POST", PURCHASES + "/" + purchase + "/hold", version(1)).error())
			.isEqualTo("403 INVALID_CSRF");
		// Before the version, which is wrong too.
		assertThat(act(browser, purchase, "hold", version(7)).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL");
		suspend(companyId);
		assertThat(act(pedro, purchase, "hold", version(1)).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(stored()).isEqualTo(before);
	}

	@Test
	void asksTheSupplierToKeepSelling() {
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", companyId);
		String before = stored();

		assertThat(browser.get(PURCHASES + "/" + purchase).body()).containsEntry("actions", List.of("cancel"));
		assertThat(act(browser, purchase, "hold", version(1)).error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertThat(stored()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "SENT", "ADJUSTED", "ON_HOLD", "DISPATCHED", "REJECTED", "CANCELLED" })
	void refusesAnOldVersionAndThenAnyOtherStatus(String status) {
		Long another = send(line(soda, 1, "1500.00"));
		jdbc.update("UPDATE purchase SET status = ?, version = 1 WHERE id = ?", status, another);
		jdbc.update("UPDATE purchase_line SET accepted_quantity = 0 WHERE purchase_id = ?", another);
		String before = stored();

		assertThat(act(browser, another, "hold", version(0)).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(act(browser, another, "hold", version(1)).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(stored()).isEqualTo(before);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			UPDATE ON product        | NEW.code = 'CHIPS'                                           | SELECT sum(reserved) FROM product                | 5
			INSERT ON purchase_event | true                                                         | SELECT count(*) FROM purchase_event              | 2
			UPDATE ON purchase_line  | NEW.product_id = (SELECT id FROM product WHERE code='CHIPS') | SELECT sum(accepted_quantity) FROM purchase_line | 5
			""")
	void staysAcceptedWithItsReserveWhenAStepFails(String when, String condition, String seen, String expected) {
		String before = stored();
		failOn(when, condition, seen);

		assertThat(act(browser, purchase, "hold", version(1)).error()).isEqualTo("500 UNEXPECTED_ERROR");

		assertThat(probe()).isEqualTo(expected);
		assertThat(stored()).isEqualTo(before);
		stopFailing();
		assertThat(act(browser, purchase, "hold", version(1)).status()).isEqualTo(200);
		assertOnHold();
	}

	@Test
	void doesOneThingWhenOneStopsItAndTheOtherSendsItAtOnce() {
		var carla = anotherSeller();

		var answers = overlapping("SELECT id FROM purchase FOR UPDATE",
				() -> act(browser, purchase, "hold", version(1)),
				() -> carla.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
						PURCHASES + "/" + purchase + "/dispatch", version(1)));

		boolean stopped = answers.getFirst().status() == 200;
		assertThat(answers).extracting(Answer::status).containsExactly(stopped ? 200 : 409, stopped ? 409 : 201);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
		assertProducts(stopped ? BEFORE : "SODA|290|0|0,CHIPS|45|0|0");
		assertPurchase(stopped ? "ON_HOLD|2" : "DISPATCHED|2");
		assertThat(rows("SELECT count(*)::text FROM shipment")).containsExactly(stopped ? "0" : "1");
	}

	// Releasing twice would take the units of another purchase.
	@Test
	void releasesOnceWhenOneStopsItAndTheOtherCancelsAtOnce() {
		Long other = send(line(soda, 10, "1500.00"), line(chips, 5, "700.00"));
		assertThat(act(browser, other, "accept", version(0)).status()).isEqualTo(200);

		var answers = overlapping("SELECT id FROM purchase FOR UPDATE",
				() -> act(browser, purchase, "hold", version(1)),
				() -> act(pedro, purchase, "cancel", "{\"version\":1,\"reason\":\"" + REASON + "\"}"));

		assertOneWon(answers);
		boolean stopped = answers.getFirst().status() == 200;
		assertProducts(RESERVED);
		assertPurchase(stopped ? "ON_HOLD|2" : "CANCELLED|2");
		assertEvents("SENT", "ACCEPTED", stopped ? "PUT_ON_HOLD" : "CANCELLED");
	}

	@Test
	void searchesTheSameForTwoAndForFiftyLines(CapturedOutput output, @Autowired LoggingSystem logging) {
		String[] many = new String[50];
		for (int number = 0; number < 50; number++) {
			many[number] = line(insertProduct(companyId, "P-" + number, "Producto", null, 5, "1.00", true), 1, "1.00");
		}
		Long large = send(many);
		assertThat(act(browser, large, "accept", version(0)).status()).isEqualTo(200);

		logging.setLogLevel("org.hibernate.SQL", LogLevel.DEBUG);
		try {
			int start = output.toString().length();
			assertThat(act(browser, purchase, "hold", version(1)).status()).isEqualTo(200);
			int middle = output.toString().length();
			assertThat(act(browser, large, "hold", version(1)).status()).isEqualTo(200);

			long two = searches(output.toString().substring(start, middle));
			assertThat(two).isPositive();
			assertThat(searches(output.toString().substring(middle))).isEqualTo(two);
		}
		finally {
			logging.setLogLevel("org.hibernate.SQL", null);
		}
	}

	private Answer hold(int version, String reason) {
		return act(browser, purchase, "hold", "{\"version\":" + version + ",\"reason\":\"" + reason + "\"}");
	}

	private void assertOnHold() {
		assertProducts(BEFORE);
		assertPurchase("ON_HOLD|2");
		assertEvents("SENT", "ACCEPTED", "PUT_ON_HOLD");
		assertAccepted("-", "-");
	}

}
