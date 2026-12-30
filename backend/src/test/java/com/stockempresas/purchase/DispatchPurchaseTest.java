package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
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
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shipment.ReservedGoods;
import com.stockempresas.shipment.ShipmentService;

/** Lucía accepted the 10 sodas and the 5 packs of chips of Pedro, and now she sends them. */
class DispatchPurchaseTest extends AbstractAnswerTest {

	private static final String KEY = "7c1f0b52-6d0e-4d0b-9a55-0c9f5b1c2f11";

	private static final String SENT = "SODA|290|0|0,CHIPS|45|0|0";

	private static final String ONE_SHIPMENT = "1|2|1|2|1";

	private static final String NO_SHIPMENT = "0|0|0|0|0";

	@BeforeEach
	void acceptThePurchase() {
		jdbc.update("UPDATE product SET barcode = '2000000000039' WHERE id = ?", chips);
		assertThat(accept(0).status()).isEqualTo(200);
		assertProducts(RESERVED);
	}

	@Test
	void sendsWhatWasReservedAndTakesItOutOfTheStock() {
		var answer = dispatch(KEY, 1);

		assertThat(answer.status()).isEqualTo(201);
		var body = answer.body();
		var lines = list(body, "lines");
		assertThat(body).isEqualTo(Map.of("id", body.get("id"), "destination", "Kiosco La Esquina", "status", "IN_TRANSIT",
				"total", 18500.0, "createdAt", clock.instant().toString(), "version", 0, "lines", lines));
		assertThat(lines).containsExactly(
				Map.of("id", lines.getFirst().get("id"), "name", "Gaseosa", "barcode", "2000000000015", "unitPrice", 1500.0,
						"sentQuantity", 10),
				Map.of("id", lines.getLast().get("id"), "name", "Papas fritas", "barcode", "2000000000039", "unitPrice", 700.0,
						"sentQuantity", 5));

		assertProducts(SENT);
		assertPurchase("DISPATCHED|2");
		assertEvents("SENT", "ACCEPTED", "DISPATCHED");
		assertAccepted("10", "5");
		assertThat(rows("SELECT concat_ws('|', id, origin_id, destination_id, status, purchase_id, request_key, version) FROM shipment"))
			.containsExactly(join(body.get("id"), companyId, kiosk, "IN_TRANSIT", purchase, KEY, 0));
		assertThat(rows("""
				SELECT concat_ws('|', shipment_id, origin_product_id, name, barcode, unit_price, sent_quantity)
				FROM shipment_line ORDER BY origin_product_id"""))
			.containsExactly(join(body.get("id"), soda, "Gaseosa", "2000000000015", "1500.00", 10),
					join(body.get("id"), chips, "Papas fritas", "2000000000039", "700.00", 5));
		assertThat(rows("""
				SELECT concat_ws('|', shipment_id, type, user_id, reason IS NULL, created_at = '%s') FROM shipment_event"""
			.formatted(clock.instant()))).containsExactly(join(body.get("id"), "DISPATCHED", userId, "t", "t"));
		assertThat(rows("""
				SELECT concat_ws('|', purchase_id, user_id, reason IS NULL, created_at = '%s') FROM purchase_event
				WHERE type = 'DISPATCHED'""".formatted(clock.instant()))).containsExactly(join(purchase, userId, "t", "t"));
		assertThat(rows("""
				SELECT concat_ws('|', product_id, company_id, type, quantity, resulting_stock, user_id, shipment_id)
				FROM stock_movement ORDER BY product_id"""))
			.containsExactly(join(soda, companyId, "SHIPMENT_DISPATCHED", -10, 290, userId, body.get("id")),
					join(chips, companyId, "SHIPMENT_DISPATCHED", -5, 45, userId, body.get("id")));
	}

	@Test
	void leavesTheReserveOfAnotherPurchase() {
		Long other = accepted(line(soda, 4, "1500.00"), line(chips, 1, "700.00"));
		assertProducts("SODA|300|14|0,CHIPS|50|6|0");

		assertThat(dispatch(KEY, 1).status()).isEqualTo(201);

		assertProducts("SODA|290|4|0,CHIPS|45|1|0");
		assertThat(dispatch(browser, other, UUID.randomUUID().toString(), 1).status()).isEqualTo(201);
		assertProducts("SODA|286|0|0,CHIPS|44|0|0");
	}

	// Nobody can take these units, so they leave even when there is nothing else.
	@Test
	void sendsTheLastUnits() {
		jdbc.update("UPDATE product SET stock = reserved");

		assertThat(dispatch(KEY, 1).status()).isEqualTo(201);
		assertProducts("SODA|0|0|0,CHIPS|0|0|0");
	}

	@Test
	void takesThePriceOfThePurchaseAndTheNameAndTheBarcodeOfToday() {
		jdbc.update("UPDATE product SET name = 'Gaseosa cola', barcode = '96385074', price = 9999, published = false WHERE id = ?",
				soda);

		var answer = dispatch(KEY, 1);

		assertThat(answer.body()).containsEntry("total", 18500.0);
		assertThat(list(answer.body(), "lines").getFirst()).containsEntry("name", "Gaseosa cola")
			.containsEntry("barcode", "96385074").containsEntry("unitPrice", 1500.0);
		assertThat(rows("SELECT concat_ws('|', name, barcode, unit_price) FROM shipment_line WHERE origin_product_id = " + soda))
			.containsExactly("Gaseosa cola|96385074|1500.00");
	}

	// The chips have no barcode, and it does not matter: they stay.
	@Test
	void leavesOutTheLinesWhereNothingWasAccepted() {
		jdbc.update("UPDATE product SET barcode = NULL WHERE id = ?", chips);
		Long adjusted = send(line(soda, 10, "1500.00"), line(chips, 5, "700.00"));
		assertThat(act(browser, adjusted, "adjust", """
				{"version":0,"lines":[{"productId":%d,"quantity":6},{"productId":%d,"quantity":0}]}""".formatted(soda, chips))
			.status()).isEqualTo(200);
		assertThat(dispatch(browser, adjusted, KEY, 1).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(act(pedro, adjusted, "confirm-adjustment", version(1)).status()).isEqualTo(200);

		var answer = dispatch(browser, adjusted, KEY, 2);

		assertThat(answer.body()).containsEntry("total", 9000.0);
		assertThat(list(answer.body(), "lines")).extracting(line -> join(line.get("name"), line.get("sentQuantity")))
			.containsExactly("Gaseosa|6");
		assertProducts("SODA|294|10|0,CHIPS|50|5|0");
		assertThat(counts()).isEqualTo("1|1|1|1|1");
	}

	// After the first answer everything changed: the version, the status and the company that buys.
	@Test
	void repeatsTheSameShipmentWithTheSameKey() {
		var first = dispatch(KEY, 1);
		suspend(kiosk);

		for (int version : List.of(1, 2)) {
			var repeated = dispatch(KEY.toUpperCase(), version);
			assertThat(repeated.status()).isEqualTo(201);
			assertThat(repeated.body()).isEqualTo(first.body());
		}
		assertSentOnce();
	}

	@Test
	void refusesAKeyThatWasUsedForSomethingElse() {
		var carla = anotherSeller();
		Long other = accepted(line(soda, 10, "1500.00"), line(chips, 5, "700.00"));
		assertThat(dispatch(KEY, 1).status()).isEqualTo(201);
		String withoutPurchase = UUID.randomUUID().toString();
		assertThat(dispatchWithoutAPurchase(withoutPurchase).status()).isEqualTo(201);
		String before = stored() + counts();

		assertThat(dispatch(browser, other, KEY, 1).error()).isEqualTo("422 KEY_REUSED");
		assertThat(dispatch(browser, other, withoutPurchase, 1).error()).isEqualTo("422 KEY_REUSED");
		assertThat(dispatchWithoutAPurchase(KEY).error()).isEqualTo("422 KEY_REUSED");
		assertThat(dispatch(carla, purchase, KEY, 1).error()).isEqualTo("422 KEY_REUSED");
		assertThat(stored() + counts()).isEqualTo(before);
	}

	@Test
	void createsOneShipmentWithADoubleClick() {
		var answers = overlapping("SELECT id FROM purchase FOR UPDATE", () -> dispatch(KEY, 1), () -> dispatch(KEY, 1));

		assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
		assertThat(answers.getFirst().body()).isEqualTo(answers.getLast().body());
		assertSentOnce();
	}

	@Test
	void createsOneShipmentWhenTwoPeopleSendItAtOnce() {
		var carla = anotherSeller();

		var answers = overlapping("SELECT id FROM purchase FOR UPDATE", () -> dispatch(KEY, 1),
				() -> dispatch(carla, purchase, UUID.randomUUID().toString(), 1));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 409);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
		assertSentOnce();
	}

	// Each one has its own purchase locked, so only the database sees that the key is the same.
	@Test
	void givesAKeyToOnlyOneOfTwoPurchasesAtOnce() {
		Long other = accepted(line(soda, 10, "1500.00"), line(chips, 5, "700.00"));

		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> dispatch(KEY, 1),
				() -> dispatch(browser, other, KEY, 1));

		assertOneGotTheKey(answers);
		assertProducts("SODA|290|10|0,CHIPS|45|5|0");
		assertThat(rows("SELECT status FROM purchase ORDER BY status")).containsExactly("ACCEPTED", "DISPATCHED");
	}

	@Test
	void givesAKeyToAPurchaseOrToAShipmentWithoutOneAtOnce() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> dispatch(KEY, 1),
				() -> dispatchWithoutAPurchase(KEY));

		assertOneGotTheKey(answers);
		boolean purchaseLeft = answers.getFirst().status() == 201;
		assertProducts(purchaseLeft ? SENT : "SODA|290|10|0,CHIPS|45|5|0");
		assertPurchase(purchaseLeft ? "DISPATCHED|2" : "ACCEPTED|1");
	}

	@Test
	void doesOneThingWhenOneCancelsAndTheOtherSendsAtOnce() {
		var answers = overlapping("SELECT id FROM purchase FOR UPDATE", () -> dispatch(KEY, 1),
				() -> act(pedro, purchase, "cancel", "{\"version\":1,\"reason\":\"" + REASON + "\"}"));

		boolean left = answers.getFirst().status() == 201;
		assertThat(answers).extracting(Answer::status).containsExactly(left ? 201 : 409, left ? 409 : 200);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
		assertProducts(left ? SENT : BEFORE);
		assertPurchase(left ? "DISPATCHED|2" : "CANCELLED|2");
		assertThat(counts()).isEqualTo(left ? ONE_SHIPMENT : NO_SHIPMENT);
	}

	// Whoever goes first, the sale sees 290 and neither takes the units of the other.
	@Test
	void sendsAndSellsWhatIsAvailableAtOnce() {
		var answers = overlapping("SELECT id FROM product WHERE id = " + soda + " FOR UPDATE", () -> dispatch(KEY, 1),
				() -> sell(soda, 290));

		assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
		assertProducts("SODA|0|0|0,CHIPS|45|0|0");
	}

	@Test
	void neverSellsWhatIsLeaving() {
		var answers = overlapping("SELECT id FROM product WHERE id = " + soda + " FOR UPDATE", () -> dispatch(KEY, 1),
				() -> sell(soda, 291));

		assertThat(answers.getFirst().status()).isEqualTo(201);
		assertThat(answers.getLast().error()).isEqualTo("409 NOT_ENOUGH_STOCK");
		assertThat(answers.getLast().body()).containsEntry("data",
				Map.of("products", List.of(Map.of("productId", soda.intValue(), "requested", 291, "available", 290))));
		assertSentOnce();
	}

	// The lines of the second one are saved in the opposite order.
	@Test
	void sendsTwoPurchasesOfTheSameProductsInAnotherOrder() {
		Long opposite = send(line(chips, 1, "700.00"));
		jdbc.update("""
				INSERT INTO purchase_line (purchase_id, supplier_id, product_id, name, unit_price, requested_quantity)
				VALUES (?, ?, ?, 'Gaseosa', 1500, 2)""", opposite, companyId, soda);
		assertThat(act(browser, opposite, "accept", version(0)).status()).isEqualTo(200);

		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> dispatch(KEY, 1),
				() -> dispatch(browser, opposite, UUID.randomUUID().toString(), 1));

		assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
		assertProducts("SODA|288|0|0,CHIPS|44|0|0");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			INSERT ON shipment       | true                   | SELECT sum(reserved) FROM product                               | 15
			UPDATE ON product        | NEW.code = 'CHIPS'     | SELECT sum(stock) FROM product                                  | 340
			INSERT ON stock_movement | NEW.quantity = -5      | SELECT count(*) FROM stock_movement                             | 1
			INSERT ON shipment_line  | NEW.sent_quantity = 5  | SELECT sum(stock) FROM product                                  | 335
			INSERT ON shipment_event | true                   | SELECT count(*) FROM shipment_line                              | 2
			INSERT ON purchase_event | true                   | SELECT count(*) FROM shipment_event                             | 1
			UPDATE ON purchase       | true                   | SELECT count(*) FROM purchase_event WHERE type = 'DISPATCHED'   | 1
			""")
	void staysAcceptedWithItsReserveWhenAStepFails(String when, String condition, String seen, String expected) {
		String before = stored();
		failOn(when, condition, seen);

		assertThat(dispatch(KEY, 1).error()).isEqualTo("500 UNEXPECTED_ERROR");

		assertThat(probe()).isEqualTo(expected);
		assertThat(stored()).isEqualTo(before);
		assertThat(counts()).isEqualTo(NO_SHIPMENT);
		stopFailing();
		assertThat(dispatch(KEY, 1).status()).isEqualTo(201);
		assertSentOnce();
	}

	// It cannot happen, so it is a failure of the system. There is enough stock, but it belongs to nobody yet.
	@Test
	void changesNothingWhenThereIsLessReservedThanAccepted() {
		jdbc.update("UPDATE product SET reserved = 4 WHERE id = ?", chips);
		String before = stored();

		assertThat(dispatch(KEY, 1).error()).isEqualTo("500 UNEXPECTED_ERROR");

		assertThat(stored()).isEqualTo(before);
		assertThat(counts()).isEqualTo(NO_SHIPMENT);
		jdbc.update("UPDATE product SET reserved = 5 WHERE id = ?", chips);
	}

	@Test
	void namesTheProductsWithoutABarcodeAndStaysAccepted() {
		jdbc.update("UPDATE product SET barcode = NULL");

		var answer = dispatch(KEY, 1);

		assertThat(answer.error()).isEqualTo("409 BARCODE_REQUIRED");
		assertThat(answer.body()).containsEntry("data", Map.of("productIds", List.of(soda.intValue(), chips.intValue())));
		assertNothingLeft();
		jdbc.update("UPDATE product SET barcode = '7790000' || lpad(id::text, 5, '0')");
		assertThat(dispatch(KEY, 1).status()).isEqualTo(201);
		assertSentOnce();
	}

	@Test
	void letsOnlyTheSupplierSend() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var marta = signedIn("marta@prueba.example");
		var platform = signedIn("platform@prueba.example");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		// Neither of them learns that the other company is suspended.
		suspend(kiosk);

		for (Long number : List.of(purchase, 999_999L)) {
			assertNotFound(dispatch(marta, number, KEY, 1));
		}
		assertThat(dispatch(platform, purchase, KEY, 1).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(dispatch(visitor, purchase, KEY, 1).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("POST", PURCHASES + "/" + purchase + "/dispatch", version(1)).error())
			.isEqualTo("403 INVALID_CSRF");
		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL");
		suspend(companyId);
		assertThat(dispatch(pedro, purchase, KEY, 1).error()).isEqualTo("403 NOT_ALLOWED");
		assertNothingLeft();
	}

	// It goes before the key: not even a shipment already sent is shown again.
	@Test
	void asksTheSupplierToKeepSelling() {
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", companyId);
		assertThat(browser.get(PURCHASES + "/" + purchase).body()).containsEntry("actions", List.of("cancel"));
		assertThat(dispatch(KEY, 1).error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertNothingLeft();

		jdbc.update("UPDATE company SET sells_to_companies = true WHERE id = ?", companyId);
		assertThat(dispatch(KEY, 1).status()).isEqualTo(201);
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", companyId);
		assertThat(dispatch(KEY, 1).error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
	}

	@Test
	void waitsWhileTheBuyerIsSuspended() {
		suspend(kiosk);

		// Before the version, which is wrong too.
		assertThat(dispatch(KEY, 7).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		assertNothingLeft();
	}

	@ParameterizedTest
	@ValueSource(strings = { "SENT", "ADJUSTED", "ON_HOLD", "DISPATCHED", "REJECTED", "CANCELLED" })
	void refusesAnOldVersionAndThenAnyOtherStatus(String status) {
		Long another = send(line(soda, 1, "1500.00"));
		jdbc.update("UPDATE purchase SET status = ?, version = 1 WHERE id = ?", status, another);
		jdbc.update("UPDATE purchase_line SET accepted_quantity = 0 WHERE purchase_id = ?", another);
		String before = stored();

		assertThat(dispatch(browser, another, KEY, 0).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(dispatch(browser, another, KEY, 1).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(stored()).isEqualTo(before);
		assertThat(counts()).isEqualTo(NO_SHIPMENT);
	}

	@Test
	void asksForAValidKeyAndForTheVersion() {
		assertRejected(act(browser, purchase, "dispatch", version(1)), "Idempotency-Key");
		assertRejected(dispatch("1-1-1-1-1", 1), "Idempotency-Key");
		assertRejected(browser.sendWithHeader("Idempotency-Key", KEY, "POST", PURCHASES + "/" + purchase + "/dispatch", "{}"),
				"version");
		assertNothingLeft();
	}

	// The other transaction has the key and does not end. This wait has no limit of its own.
	@Test
	void answersBusyWhenTheKeyIsNotReleased(@Autowired DataSource dataSource) throws SQLException {
		try (var other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			other.createStatement().execute("""
					INSERT INTO shipment (origin_id, destination_id, status, request_key, request_hash)
					VALUES (%d, %d, 'IN_TRANSIT', '%s', repeat('0', 64))""".formatted(companyId, kiosk, KEY));

			assertThat(dispatch(KEY, 1).error()).isEqualTo("503 BUSY");
			other.rollback();
		}
		assertNothingLeft();
		assertThat(dispatch(KEY, 1).status()).isEqualTo(201);
	}

	@Test
	void searchesTheSameForTwoAndForFiftyLines(CapturedOutput output, @Autowired LoggingSystem logging) {
		String[] many = new String[50];
		for (int number = 0; number < 50; number++) {
			many[number] = line(insertProduct(companyId, "P-" + number, "Producto", "77900000" + (1000 + number), 5, "1.00", true), 1, "1.00");
		}
		Long large = accepted(many);

		logging.setLogLevel("org.hibernate.SQL", LogLevel.DEBUG);
		try {
			int start = output.toString().length();
			assertThat(dispatch(KEY, 1).status()).isEqualTo(201);
			int middle = output.toString().length();
			assertThat(dispatch(browser, large, UUID.randomUUID().toString(), 1).status()).isEqualTo(201);

			long two = searches(output.toString().substring(start, middle));
			assertThat(two).isPositive();
			assertThat(searches(output.toString().substring(middle))).isEqualTo(two);
		}
		finally {
			logging.setLogLevel("org.hibernate.SQL", null);
		}
	}

	@Test
	void takesOutOnlyInsideATransactionAndOnlyFromTheOwnCompany(@Autowired StockService stock,
			@Autowired ShipmentService shipments, @Autowired TransactionTemplate transaction) {
		Long theirs = insertProduct(kiosk, "THEIRS", "Ajeno", "96385074", 5, "1.00", true);
		var goods = new ReservedGoods(purchase, kiosk, List.of(new ReservedGoods.Line(soda, 1, BigDecimal.ONE)));

		asLucia(lucia -> {
			assertThatThrownBy(() -> shipments.dispatchReserved(lucia, IdempotencyKey.of(KEY), goods))
				.isInstanceOf(IllegalTransactionStateException.class);
			assertThatThrownBy(() -> stock.dispatchReserved(lucia, 1L, List.of(new DispatchItem(soda, 1))))
				.isInstanceOf(IllegalTransactionStateException.class);
			assertThatThrownBy(() -> transaction.executeWithoutResult(
					status -> stock.dispatchReserved(lucia, 1L, List.of(new DispatchItem(theirs, 1)))))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("A product to send is missing");
		});

		assertProducts(RESERVED + ",THEIRS|5|0|0");
		assertThat(counts()).isEqualTo(NO_SHIPMENT);
	}

	private Answer dispatch(String key, int version) {
		return dispatch(browser, purchase, key, version);
	}

	private Answer dispatch(Browser person, Long id, String key, int version) {
		return person.sendWithHeader("Idempotency-Key", key, "POST", PURCHASES + "/" + id + "/dispatch", version(version));
	}

	/** The same units, for the same company. */
	private Answer dispatchWithoutAPurchase(String key) {
		return browser.sendWithHeader("Idempotency-Key", key, "POST", "/api/v1/shipments", """
				{"destinationId":%d,"lines":[{"productId":%d,"quantity":10},{"productId":%d,"quantity":5}]}"""
			.formatted(kiosk, soda, chips));
	}

	private Long accepted(String... lines) {
		Long id = send(lines);
		assertThat(act(browser, id, "accept", version(0)).status()).isEqualTo(200);
		return id;
	}

	private void assertOneGotTheKey(List<Answer> answers) {
		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 422);
		assertThat(answers).filteredOn(answer -> answer.status() == 422).extracting(Answer::error)
			.containsExactly("422 KEY_REUSED");
		assertThat(rows("SELECT count(*)::text FROM shipment")).containsExactly("1");
	}

	private void assertSentOnce() {
		assertProducts(SENT);
		assertPurchase("DISPATCHED|2");
		assertEvents("SENT", "ACCEPTED", "DISPATCHED");
		assertThat(counts()).isEqualTo(ONE_SHIPMENT);
	}

	private void assertNothingLeft() {
		assertProducts(RESERVED);
		assertPurchase("ACCEPTED|1");
		assertEvents("SENT", "ACCEPTED");
		assertThat(counts()).isEqualTo(NO_SHIPMENT);
	}

	/** Shipments, their lines, their events, the movements, and the purchases that say they left. */
	private String counts() {
		return rows("""
				SELECT concat_ws('|', (SELECT count(*) FROM shipment), (SELECT count(*) FROM shipment_line),
				(SELECT count(*) FROM shipment_event), (SELECT count(*) FROM stock_movement),
				(SELECT count(*) FROM purchase_event WHERE type = 'DISPATCHED'))""").getFirst();
	}

}
