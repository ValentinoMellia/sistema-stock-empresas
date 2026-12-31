package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;
import com.stockempresas.product.DispatchItem;
import com.stockempresas.product.StockService;

/** Lucía, who sells, accepts or rejects what Pedro asked for. */
class AcceptPurchaseTest extends AbstractAnswerTest {

	@Test
	void reservesWhatWasAskedWithoutMovingTheStock() {
		var answer = accept(0);

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(browser.get(PURCHASES + "/" + purchase).body())
			.containsEntry("status", "ACCEPTED")
			.containsEntry("version", 1)
			.containsEntry("total", 18500.0)
			.containsEntry("actions", List.of("cancel", "dispatch", "hold"));
		assertThat(list(answer.body(), "lines"))
			.extracting(line -> join(line.get("acceptedQuantity"), line.get("stock"), line.get("available")))
			.containsExactly("10|300|290", "5|50|45");
		for (Browser person : List.of(pedro, browser)) {
			assertThat(list(person.get(PURCHASES + "/" + purchase).body(), "events"))
				.extracting(event -> join(event.get("type"), event.get("user"), event.get("reason")))
				.containsExactly("SENT|Pedro Prueba|null", "ACCEPTED|Lucía Prueba|null");
		}

		assertProducts(RESERVED);
		assertPurchase("ACCEPTED|1");
		assertAccepted("10", "5");
		assertThat(rows("""
				SELECT concat_ws('|', purchase_id, user_id, reason IS NULL, created_at = '%s') FROM purchase_event
				WHERE type = 'ACCEPTED'""".formatted(clock.instant())))
			.containsExactly(join(purchase, userId, "t", "t"));
		assertThat(rows("SELECT id::text FROM stock_movement")).isEmpty();
	}

	@Test
	void reservesNothingAndNamesEveryProductThatIsNotEnough() {
		jdbc.update("UPDATE product SET stock = 4 WHERE id = ?", chips);

		assertNotEnough(accept(0), shortage(chips, 5, 4));
		assertProducts("SODA|300|0|0,CHIPS|4|0|0");

		jdbc.update("UPDATE product SET stock = 9 WHERE id = ?", soda);

		assertNotEnough(accept(0), shortage(soda, 10, 9), shortage(chips, 5, 4));
		assertProducts("SODA|9|0|0,CHIPS|4|0|0");
		assertPurchase("SENT|0");
		assertEvents("SENT");
		assertAccepted("-", "-");
	}

	// The price was fixed when the purchase was sent, and the barcode is only needed to dispatch.
	@Test
	void acceptsWhateverHappenedToTheProductAfter() {
		jdbc.update("UPDATE product SET price = NULL, published = false, barcode = NULL");

		assertThat(accept(0).body()).containsEntry("status", "ACCEPTED").containsEntry("total", 18500.0);
		assertProducts(RESERVED);
	}

	@Test
	void neitherSellsNorSendsWhatIsReserved() {
		assertThat(accept(0).status()).isEqualTo(200);

		assertNotEnough(sell(soda, 291), shortage(soda, 291, 290));
		assertNotEnough(dispatch(291), shortage(soda, 291, 290));
		assertProducts(RESERVED);

		assertThat(dispatch(90).status()).isEqualTo(201);
		assertThat(sell(soda, 200).status()).isEqualTo(201);
		assertNotEnough(sell(soda, 1), shortage(soda, 1, 0));
		assertProducts("SODA|10|10|0,CHIPS|50|5|0");
	}

	@Test
	void rejectsWithAReasonThatBothCompaniesSee() {
		var answer = reject(0, "  " + REASON + "  ");

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(browser.get(PURCHASES + "/" + purchase).body())
			.containsEntry("status", "REJECTED")
			.containsEntry("version", 1)
			.containsEntry("actions", List.of());
		for (Browser person : List.of(pedro, browser)) {
			assertThat(list(person.get(PURCHASES + "/" + purchase).body(), "events"))
				.extracting(event -> join(event.get("type"), event.get("user"), event.get("reason")))
				.containsExactly("SENT|Pedro Prueba|null", "REJECTED|Lucía Prueba|" + REASON);
		}
		assertProducts(BEFORE);
		assertPurchase("REJECTED|1");
		assertAccepted("-", "-");
		assertThat(rows("""
				SELECT concat_ws('|', purchase_id, user_id, reason, created_at = '%s') FROM purchase_event
				WHERE type = 'REJECTED'""".formatted(clock.instant())))
			.containsExactly(join(purchase, userId, REASON, "t"));
		assertThat(rows("SELECT id::text FROM stock_movement")).isEmpty();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			accept | version | {}
			accept | version | {"version":null}
			reject | version | {"reason":"No llegamos"}
			reject | reason  | {"version":0}
			reject | reason  | {"version":0,"reason":""}
			reject | reason  | {"version":0,"reason":"   "}
			reject | reason  | {"version":0,"reason":"nulo\\u0000"}
			""")
	void namesTheWrongField(String action, String field, String json) {
		assertRejected(act(browser, purchase, action, json), field);
		assertNothingChanged();
	}

	@Test
	void takesAReasonOfUpToFiveHundredCharacters() {
		assertRejected(reject(0, "a".repeat(501)), "reason");
		assertNothingChanged();

		assertThat(reject(0, "a".repeat(500)).status()).isEqualTo(200);
		assertThat(rows("SELECT reason FROM purchase_event WHERE type = 'REJECTED'")).containsExactly("a".repeat(500));
	}

	@ParameterizedTest
	@ValueSource(strings = { "accept", "reject" })
	void letsOnlyTheSupplierAnswer(String action) {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var marta = signedIn("marta@prueba.example");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		String json = body(0);

		assertThat(act(pedro, purchase, action, json).error()).isEqualTo("403 NOT_ALLOWED");
		for (Long number : List.of(purchase, 999_999L)) {
			assertNotFound(act(marta, number, action, json));
		}
		assertThat(act(signedIn("platform@prueba.example"), purchase, action, json).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(act(visitor, purchase, action, json).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("POST", PURCHASES + "/" + purchase + "/" + action, json).error())
			.isEqualTo("403 INVALID_CSRF");
		assertNothingChanged();
	}

	@ParameterizedTest
	@ValueSource(strings = { "accept", "reject" })
	void asksTheSupplierToKeepSelling(String action) {
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", companyId);

		assertThat(act(browser, purchase, action, body(0)).error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertThat(browser.get(PURCHASES + "/" + purchase).body()).containsEntry("actions", List.of("cancel"));
		assertNothingChanged();
	}

	// Who is not part of the purchase, or cannot do it, does not learn that the other is suspended.
	@ParameterizedTest
	@ValueSource(strings = { "accept", "reject" })
	void saysThatTheOtherCompanyIsSuspendedOnlyToTheSupplier(String action) {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		var marta = signedIn("marta@prueba.example");
		suspend(kiosk);

		assertThat(act(browser, purchase, action, body(7)).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		assertThat(browser.get(PURCHASES + "/" + purchase).body()).containsEntry("actions", List.of());
		assertNotFound(act(marta, purchase, action, body(0)));

		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL");
		suspend(companyId);
		assertThat(act(pedro, purchase, action, body(0)).error()).isEqualTo("403 NOT_ALLOWED");
		assertNothingChanged();
	}

	@ParameterizedTest
	@ValueSource(strings = { "accept", "reject" })
	void refusesAnOldVersionBeforeLookingAtTheStatus(String action) {
		assertThat(act(browser, purchase, action, body(0)).status()).isEqualTo(200);
		String before = stored();

		assertThat(act(browser, purchase, action, body(0)).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(act(browser, purchase, action, body(1)).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(stored()).isEqualTo(before);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			accept | UPDATE ON product        | NEW.code = 'CHIPS'         | SELECT sum(reserved) FROM product                              | 10
			accept | UPDATE ON purchase_line  | NEW.accepted_quantity = 5  | SELECT sum(accepted_quantity) FROM purchase_line               | 10
			accept | INSERT ON purchase_event | true                       | SELECT count(*) FROM purchase_event                            | 1
			accept | UPDATE ON purchase       | true                       | SELECT count(*) FROM purchase_event WHERE type = 'ACCEPTED'    | 1
			reject | INSERT ON purchase_event | true                       | SELECT count(*) FROM purchase_event                            | 1
			reject | UPDATE ON purchase       | true                       | SELECT count(*) FROM purchase_event WHERE type = 'REJECTED'    | 1
			""")
	void leavesNoTraceWhenAStepFails(String action, String when, String condition, String seen, String expected) {
		failOn(when, condition, seen);

		assertThat(act(browser, purchase, action, body(0)).error()).isEqualTo("500 UNEXPECTED_ERROR");

		assertThat(probe()).isEqualTo(expected);
		assertNothingChanged();
		stopFailing();
		assertThat(act(browser, purchase, action, body(0)).status()).isEqualTo(200);
	}

	@Test
	void reservesOnceWhenTwoPeopleAcceptAtOnce() {
		var carla = anotherSeller();

		assertOneWon(overlapping("SELECT id FROM purchase FOR UPDATE", () -> accept(0),
				() -> act(carla, purchase, "accept", version(0))));

		assertProducts(RESERVED);
		assertPurchase("ACCEPTED|1");
		assertEvents("SENT", "ACCEPTED");
	}

	@Test
	void doesOneThingWhenSomeoneAcceptsAndSomeoneRejectsAtOnce() {
		var carla = anotherSeller();

		var answers = overlapping("SELECT id FROM purchase FOR UPDATE", () -> accept(0),
				() -> act(carla, purchase, "reject", body(0)));

		assertOneWon(answers);
		boolean accepted = answers.getFirst().status() == 200;
		assertProducts(accepted ? RESERVED : BEFORE);
		assertPurchase(accepted ? "ACCEPTED|1" : "REJECTED|1");
		assertEvents("SENT", accepted ? "ACCEPTED" : "REJECTED");
	}

	@Test
	void givesTheLastUnitsToOnlyOneOfTwoPurchases() {
		jdbc.update("UPDATE product SET stock = 5 WHERE id = ?", soda);
		Long one = send(line(soda, 5, "1500.00"));
		Long other = send(line(soda, 5, "1500.00"));

		var answers = overlapping("SELECT id FROM product WHERE id = " + soda + " FOR UPDATE",
				() -> act(browser, one, "accept", version(0)), () -> act(browser, other, "accept", version(0)));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(200, 409);
		assertThat(answers).filteredOn(answer -> answer.status() == 409)
			.singleElement()
			.satisfies(answer -> assertNotEnough(answer, shortage(soda, 5, 0)));
		assertProducts("SODA|5|5|0,CHIPS|50|0|0");
		assertThat(rows("SELECT status FROM purchase WHERE id <> " + purchase + " ORDER BY status"))
			.containsExactly("ACCEPTED", "SENT");
	}

	// The lines of the second one are saved in the opposite order.
	@Test
	void acceptsTwoPurchasesOfTheSameProductsInAnotherOrder() {
		Long other = send(line(chips, 1, "700.00"));
		jdbc.update("""
				INSERT INTO purchase_line (purchase_id, supplier_id, product_id, name, unit_price, requested_quantity)
				VALUES (?, ?, ?, 'Gaseosa', 1500, 2)""", other, companyId, soda);

		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> accept(0),
				() -> act(browser, other, "accept", version(0)));

		assertThat(answers).extracting(Answer::status).containsExactly(200, 200);
		assertProducts("SODA|300|12|0,CHIPS|50|6|0");
	}

	// The soda has the lowest id, but it is after the chips on disk, because of the last update.
	@Test
	void locksTheProductsByIdWhateverTheirPlace(@Autowired TransactionTemplate transaction) {
		jdbc.update("UPDATE product SET price = 1 WHERE id = ?", soda);

		var answer = transaction.execute(status -> {
			jdbc.queryForList("SELECT id FROM product WHERE id = ? FOR UPDATE", soda);
			var running = CompletableFuture.supplyAsync(() -> accept(0));
			waitUntilBlocked(1);
			assertThat(rows("SELECT code FROM product WHERE id = " + chips + " FOR UPDATE SKIP LOCKED"))
				.containsExactly("CHIPS");
			return running;
		}).join();

		assertThat(answer.status()).isEqualTo(200);
		assertProducts(RESERVED);
	}

	@Test
	void neverSellsWhatIsBeingAccepted() {
		jdbc.update("UPDATE product SET stock = 15 WHERE id = ?", soda);

		var answers = overlapping("SELECT id FROM product WHERE id = " + soda + " FOR UPDATE", () -> accept(0),
				() -> sell(soda, 10));

		boolean accepted = answers.getFirst().status() == 200;
		assertThat(answers).extracting(Answer::status).containsExactly(accepted ? 200 : 409, accepted ? 409 : 201);
		assertNotEnough(accepted ? answers.getLast() : answers.getFirst(), shortage(soda, 10, 5));
		assertProducts(accepted ? "SODA|15|10|0,CHIPS|50|5|0" : "SODA|5|0|0,CHIPS|50|0|0");
		assertPurchase(accepted ? "ACCEPTED|1" : "SENT|0");
	}

	@Test
	void neverSendsWithoutAPurchaseWhatIsBeingAccepted() {
		jdbc.update("UPDATE product SET stock = 15 WHERE id = ?", soda);

		var answers = overlapping("SELECT id FROM product WHERE id = " + soda + " FOR UPDATE", () -> accept(0),
				() -> dispatch(10));

		boolean accepted = answers.getFirst().status() == 200;
		assertThat(answers).extracting(Answer::status).containsExactly(accepted ? 200 : 409, accepted ? 409 : 201);
		assertNotEnough(accepted ? answers.getLast() : answers.getFirst(), shortage(soda, 10, 5));
		assertProducts(accepted ? "SODA|15|10|0,CHIPS|50|5|0" : "SODA|5|0|0,CHIPS|50|0|0");
		assertPurchase(accepted ? "ACCEPTED|1" : "SENT|0");
		assertThat(rows("SELECT id::text FROM shipment")).hasSize(accepted ? 0 : 1);
	}

	// Martín counted 5 sodas, and the purchase needs 10.
	@Test
	void neverCorrectsTheStockBelowWhatIsBeingAccepted() {
		insertUser(companyId, "martin@prueba.example", "SUPERVISOR");
		var martin = signedIn("martin@prueba.example");

		var answers = overlapping("SELECT id FROM product WHERE id = " + soda + " FOR UPDATE", () -> accept(0),
				() -> martin.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
						"/api/v1/products/" + soda + "/corrections",
						"{\"newStock\":5,\"seenStock\":300,\"reason\":\"Conteo\",\"version\":0}"));

		boolean accepted = answers.getFirst().status() == 200;
		if (accepted) {
			assertThat(answers.getLast().error()).isEqualTo("409 BELOW_RESERVED");
			assertThat(answers.getLast().body()).containsEntry("data", Map.of("reserved", 10));
		}
		else {
			assertThat(answers.getLast().status()).isEqualTo(201);
			assertNotEnough(answers.getFirst(), shortage(soda, 10, 5));
		}
		assertProducts(accepted ? RESERVED : "SODA|5|0|1,CHIPS|50|0|0");
		assertPurchase(accepted ? "ACCEPTED|1" : "SENT|0");
		assertThat(rows("SELECT quantity::text FROM stock_movement")).isEqualTo(accepted ? List.of() : List.of("-295"));
	}

	@Test
	void answersBusyWhenThePurchaseIsNotReleased(@Autowired DataSource dataSource) throws SQLException {
		try (var other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			other.createStatement().execute("SELECT 1 FROM purchase FOR UPDATE");

			assertThat(accept(0).error()).isEqualTo("503 BUSY");
		}
		assertNothingChanged();
	}

	@Test
	void neverReservesOutsideATransaction(@Autowired StockService stock) {
		asLucia(lucia -> assertThatThrownBy(() -> stock.reserve(lucia, List.of(new DispatchItem(soda, 1))))
			.isInstanceOf(IllegalTransactionStateException.class));
		assertNothingChanged();
	}

	@Test
	void searchesTheSameForTwoAndForFiftyLines(CapturedOutput output, @Autowired LoggingSystem logging) {
		String[] many = new String[50];
		for (int number = 0; number < 50; number++) {
			many[number] = line(insertProduct(companyId, "P-" + number, "Producto", null, 5, "1.00", true), 1, "1.00");
		}
		Long large = send(many);

		logging.setLogLevel("org.hibernate.SQL", LogLevel.DEBUG);
		try {
			int start = output.toString().length();
			assertThat(accept(0).status()).isEqualTo(200);
			int middle = output.toString().length();
			assertThat(act(browser, large, "accept", version(0)).status()).isEqualTo(200);

			long two = searches(output.toString().substring(start, middle));
			assertThat(two).isPositive();
			assertThat(searches(output.toString().substring(middle))).isEqualTo(two);
		}
		finally {
			logging.setLogLevel("org.hibernate.SQL", null);
		}
	}

	/** Good for both actions: accepting ignores the reason. */
	private String body(int version) {
		return "{\"version\":" + version + ",\"reason\":\"" + REASON + "\"}";
	}

	private Answer dispatch(int quantity) {
		return browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", "/api/v1/shipments",
				"{\"destinationId\":%d,\"lines\":[{\"productId\":%d,\"quantity\":%d}]}".formatted(kiosk, soda, quantity));
	}

	@SafeVarargs
	private void assertNotEnough(Answer answer, Map<String, Object>... products) {
		assertThat(answer.error()).isEqualTo("409 NOT_ENOUGH_STOCK");
		assertThat(answer.body()).containsEntry("data", Map.of("products", List.of(products)));
	}

	private Map<String, Object> shortage(Long product, int requested, int available) {
		return Map.of("productId", product.intValue(), "requested", requested, "available", available);
	}

}
