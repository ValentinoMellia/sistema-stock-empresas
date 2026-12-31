package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Pedro wants 20 sodas and not 10, no chips, and 3 waters that he had forgotten. */
class ModifyPurchaseTest extends AbstractAnswerTest {

	private static final String UNTOUCHED = BEFORE + ",WATER|40|0|0";

	private Long water;

	@BeforeEach
	void publishWater() {
		water = insertProduct(companyId, "WATER", "Agua", "2000000000046", 40, "500.00", true);
	}

	@Test
	void changesTheLinesOfAPurchaseThatNobodyAnswered() {
		var answer = modify(0, line(water, 3, "500"), line(soda, 20, "1500.00"));

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(pedro.get(PURCHASES + "/" + purchase).body())
			.containsEntry("status", "SENT")
			.containsEntry("version", 1)
			.containsEntry("total", 31500.0)
			.containsEntry("actions", List.of("cancel", "lines"));
		assertThat(list(answer.body(), "lines"))
			.extracting(line -> join(line.get("name"), line.get("requestedQuantity"), line.get("acceptedQuantity"),
					line.get("stock"), line.get("available")))
			.containsExactly("Gaseosa|20|null|null|null", "Agua|3|null|null|null");
		for (Browser person : List.of(pedro, browser)) {
			assertThat(list(person.get(PURCHASES + "/" + purchase).body(), "events"))
				.extracting(event -> join(event.get("type"), event.get("user"), event.get("reason")))
				.containsExactly("SENT|Pedro Prueba|null", "MODIFIED|Pedro Prueba|null");
		}
		assertModified();
		assertThat(rows("""
				SELECT concat_ws('|', purchase_id, supplier_id, name, barcode, unit_price) FROM purchase_line
				ORDER BY id""")).containsExactly(join(purchase, companyId, "Gaseosa", "2000000000015", "1500.00"),
						join(purchase, companyId, "Agua", "2000000000046", "500.00"));
		assertThat(rows("""
				SELECT concat_ws('|', purchase_id, user_id, created_at = '%s') FROM purchase_event
				WHERE type = 'MODIFIED'""".formatted(clock.instant()))).containsExactly(join(purchase, pedroId, "t"));
		assertThat(rows("SELECT id::text FROM stock_movement")).isEmpty();
	}

	@Test
	void copiesThePriceTheNameAndTheBarcodeOfToday() {
		jdbc.update("UPDATE product SET price = 1650, name = 'Gaseosa cola', barcode = '96385074' WHERE id = ?", soda);

		assertThat(modify(0, line(soda, 10, "1650")).body()).containsEntry("total", 16500.0);

		assertThat(rows("SELECT concat_ws('|', name, barcode, unit_price) FROM purchase_line"))
			.containsExactly("Gaseosa cola|96385074|1650.00");
	}

	@Test
	void raisesTheVersionEachTimeEvenWithTheSameLines() {
		for (int version = 0; version < 3; version++) {
			assertThat(modify(version, line(soda, 10, "1500.00"), line(chips, 5, "700.00")).body())
				.containsEntry("version", version + 1);
		}
		assertPurchase("SENT|3");
		assertEvents("SENT", "MODIFIED", "MODIFIED", "MODIFIED");
	}

	@Test
	void sendsAgainWhatTheSupplierStoppedAndItHasToBeAcceptedAgain() {
		assertThat(accept(0).status()).isEqualTo(200);
		assertProducts(RESERVED + ",WATER|40|0|0");
		assertThat(act(browser, purchase, "hold", version(1)).status()).isEqualTo(200);
		assertProducts(UNTOUCHED);
		assertThat(pedro.get(PURCHASES + "/" + purchase).body()).containsEntry("actions", List.of("cancel", "lines"));

		var modified = modify(2, line(soda, 20, "1500.00"));

		assertThat(modified.body()).containsEntry("status", "SENT").containsEntry("version", 3).containsEntry("total", 30000.0);
		assertProducts(UNTOUCHED);
		assertAccepted("-");
		assertThat(dispatch(3).error()).isEqualTo("409 INVALID_STATUS");

		assertThat(accept(3).status()).isEqualTo(200);
		assertProducts("SODA|300|20|0,CHIPS|50|0|0,WATER|40|0|0");
		assertReservedIsWhatWasAccepted();

		var shipment = dispatch(4);

		assertThat(shipment.status()).isEqualTo(201);
		assertThat(shipment.body()).containsEntry("total", 30000.0);
		assertProducts("SODA|280|0|0,CHIPS|50|0|0,WATER|40|0|0");
		assertPurchase("DISPATCHED|5");
		assertEvents("SENT", "ACCEPTED", "PUT_ON_HOLD", "MODIFIED", "ACCEPTED", "DISPATCHED");
	}

	@Test
	void namesEveryPriceThatChanged() {
		jdbc.update("UPDATE product SET price = 1650 WHERE id = ?", soda);
		jdbc.update("UPDATE product SET price = 699.99 WHERE id = ?", chips);
		String before = stored();

		var answer = modify(0, line(chips, 5, "700.00"), line(soda, 20, "1500.00"), line(water, 3, "500.00"));

		assertThat(answer.error()).isEqualTo("409 PRICE_CHANGED");
		assertThat(answer.body()).containsEntry("data", Map.of("prices",
				List.of(Map.of("productId", soda.intValue(), "seenPrice", 1500.0, "currentPrice", 1650.0),
						Map.of("productId", chips.intValue(), "seenPrice", 700.0, "currentPrice", 699.99))));
		assertThat(stored()).isEqualTo(before);
	}

	// The supplier cannot change, so the products of another one are as good as missing. Neither can the hidden ones stay.
	@Test
	void answersTheSameForEveryProductThatIsNotForSale() {
		Long theirs = insertProduct(insertCompany("Mayorista Norte", "30999999993"), "THEIRS", "Ajeno", null, 10, "5.00", true);
		jdbc.update("UPDATE product SET published = false WHERE id = ?", chips);
		String before = stored();

		assertUnavailable(modify(0, line(soda, 20, "1500.00"), line(chips, 5, "700.00")), chips);
		assertUnavailable(modify(0, line(999_999L, 1, "1"), line(theirs, 1, "5"), line(chips, 1, "1")), chips, theirs, 999_999L);
		assertUnavailable(put(pedro, purchase, "{\"supplierId\":%d,%s".formatted(kiosk, body(0, line(theirs, 1, "5.00")).substring(1))),
				theirs);
		assertThat(stored()).isEqualTo(before);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			version            | {"lines":[{"productId":S,"quantity":1,"seenPrice":1500}]}
			lines              | {"version":0}
			lines              | {"version":0,"lines":[]}
			lines              | {"version":0,"lines":[{"productId":S,"quantity":1,"seenPrice":1500},{"productId":S,"quantity":2,"seenPrice":1500}]}
			lines[0]           | {"version":0,"lines":[null]}
			lines[0].productId | {"version":0,"lines":[{"quantity":1,"seenPrice":1500}]}
			lines[0].quantity  | {"version":0,"lines":[{"productId":S,"quantity":0,"seenPrice":1500}]}
			lines[0].quantity  | {"version":0,"lines":[{"productId":S,"quantity":1000001,"seenPrice":1500}]}
			lines[0].seenPrice | {"version":0,"lines":[{"productId":S,"quantity":1}]}
			lines[0].seenPrice | {"version":0,"lines":[{"productId":S,"quantity":1,"seenPrice":1e999999999}]}
			""")
	void namesTheWrongField(String field, String json) {
		String before = stored();

		assertRejected(put(pedro, purchase, json.replace("S", "" + soda)), field);
		assertThat(stored()).isEqualTo(before);
	}

	@Test
	void takesUpToAHundredProducts() {
		var lines = LongStream.rangeClosed(1, 100)
			.mapToObj(number -> insertProduct(companyId, "P-" + number, "Producto", null, 0, "1.00", true))
			.map(product -> line(product, 1, "1.00"))
			.toArray(String[]::new);
		String before = stored();

		assertRejected(modify(0, String.join(",", lines), line(soda, 1, "1500.00")), "lines");
		assertThat(stored()).isEqualTo(before);

		assertThat(modify(0, lines).body()).containsEntry("total", 100.0);
		assertThat(rows("SELECT count(*)::text FROM purchase_line")).containsExactly("100");
	}

	// Who cannot do it does not learn that the other company is suspended.
	@Test
	void letsOnlyTheBuyerChangeIt() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var marta = signedIn("marta@prueba.example");
		var platform = signedIn("platform@prueba.example");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		String json = body(0, line(soda, 20, "1500.00"));
		suspend(companyId);
		String before = stored();

		for (Long number : List.of(purchase, 999_999L)) {
			assertNotFound(put(marta, number, json));
		}
		assertThat(put(platform, purchase, json).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(put(visitor, purchase, json).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(pedro.sendWithoutCsrf("PUT", PURCHASES + "/" + purchase + "/lines", json).error())
			.isEqualTo("403 INVALID_CSRF");
		// Before the version and the products, which are wrong too.
		assertThat(modify(7, line(999_999L, 1, "1")).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL");
		suspend(kiosk);
		assertThat(put(browser, purchase, json).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(stored()).isEqualTo(before);
	}

	// An old version and the status go before the products, which are wrong too.
	@ParameterizedTest
	@EnumSource(names = { "ADJUSTED", "ACCEPTED", "DISPATCHED", "REJECTED", "CANCELLED" })
	void refusesAnOldVersionAndThenAnyOtherStatus(PurchaseStatus status) {
		Long another = send(line(soda, 1, "1500.00"));
		jdbc.update("UPDATE purchase SET status = ?, version = 1 WHERE id = ?", status.name(), another);
		jdbc.update("UPDATE purchase_line SET accepted_quantity = 0 WHERE purchase_id = ?", another);
		String before = stored();

		assertThat(put(pedro, another, body(0, line(999_999L, 1, "1"))).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(put(pedro, another, body(1, line(999_999L, 1, "1"))).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(stored()).isEqualTo(before);
	}

	// The old lines are deleted before the new ones are saved: the probe counts what was left of them.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			DELETE ON purchase_line  | OLD.requested_quantity = 5  | SELECT count(*) FROM purchase_line                             | 1
			INSERT ON purchase_line  | NEW.requested_quantity = 3  | SELECT sum(requested_quantity) FROM purchase_line              | 20
			INSERT ON purchase_event | true                        | SELECT sum(requested_quantity) FROM purchase_line              | 23
			UPDATE ON purchase       | true                        | SELECT version + 1 FROM purchase                               | 1
			""")
	void keepsThePurchaseOfBeforeWhenAStepFails(String when, String condition, String seen, String expected) {
		String before = stored();
		failOn(when, condition, seen);

		assertThat(modifyBoth(0).error()).isEqualTo("500 UNEXPECTED_ERROR");

		assertThat(probe()).isEqualTo(expected);
		assertThat(stored()).isEqualTo(before);
		stopFailing();
		assertThat(modifyBoth(0).status()).isEqualTo(200);
		assertModified();
	}

	// If the change goes first, Lucía is told: she never accepts 20 when her screen shows 10.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void neverAcceptsWhatTheSupplierDidNotSee(boolean changesFirst) {
		var answers = changesFirst ? inOrder(() -> modifyBoth(0), () -> accept(0)) : inOrder(() -> accept(0), () -> modifyBoth(0));

		assertThat(answers.getFirst().status()).isEqualTo(200);
		assertThat(answers.getLast().error()).isEqualTo("409 VERSION_CONFLICT");
		if (changesFirst) {
			assertModified();
			assertThat(accept(1).status()).isEqualTo(200);
			assertProducts("SODA|300|20|0,CHIPS|50|0|0,WATER|40|3|0");
		}
		else {
			assertProducts(RESERVED + ",WATER|40|0|0");
			assertPurchase("ACCEPTED|1");
			assertAccepted("10", "5");
			assertThat(modifyBoth(1).error()).isEqualTo("409 INVALID_STATUS");
		}
	}

	@Test
	void keepsTheLinesOfOnlyOneWhenTwoPeopleChangeItAtOnce() {
		insertUser(kiosk, "ana@prueba.example", "OPERATOR");
		var ana = signedIn("ana@prueba.example");

		var answers = overlapping("SELECT id FROM purchase FOR UPDATE", () -> modifyBoth(0),
				() -> put(ana, purchase, body(0, line(soda, 7, "1500.00"))));

		assertOneWon(answers);
		assertThat(rows("SELECT requested_quantity::text FROM purchase_line ORDER BY id"))
			.isEqualTo(answers.getFirst().status() == 200 ? List.of("20", "3") : List.of("7"));
		assertPurchase("SENT|1");
		assertEvents("SENT", "MODIFIED");
	}

	// The key keeps what was sent the first time.
	@Test
	void repeatsThePurchaseAsItIsNowWithItsFirstKey() {
		String key = UUID.randomUUID().toString();
		String json = "{\"supplierId\":%d,\"lines\":[%s]}".formatted(companyId, line(soda, 10, "1500.00"));
		var sent = pedro.sendWithHeader("Idempotency-Key", key, "POST", PURCHASES, json);
		Long id = ((Number) sent.body().get("id")).longValue();
		String hash = "SELECT request_hash FROM purchase WHERE id = " + id;
		var first = rows(hash);
		var modified = put(pedro, id, body(0, line(soda, 20, "1500.00")));
		assertThat(modified.status()).isEqualTo(200);

		var repeated = pedro.sendWithHeader("Idempotency-Key", key, "POST", PURCHASES, json);

		assertThat(repeated.status()).isEqualTo(201);
		assertThat(repeated.body()).isEqualTo(modified.body()).containsEntry("total", 30000.0);
		assertThat(rows(hash)).isEqualTo(first);
		assertThat(pedro.sendWithHeader("Idempotency-Key", key, "POST", PURCHASES, json.replace(":10,", ":20,")).error())
			.isEqualTo("422 KEY_REUSED");
		assertThat(rows("SELECT count(*)::text FROM purchase")).containsExactly("2");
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
			assertThat(modifyBoth(0).status()).isEqualTo(200);
			int middle = output.toString().length();
			assertThat(put(pedro, large, body(0, many)).status()).isEqualTo(200);

			String two = output.toString().substring(start, middle);
			String fifty = output.toString().substring(middle);
			assertThat(searches(two)).isPositive();
			assertThat(searches(fifty)).isEqualTo(searches(two));
			// The old lines go together.
			assertThat(fifty.lines().filter(row -> row.contains(": delete "))).hasSize(1);
		}
		finally {
			logging.setLogLevel("org.hibernate.SQL", null);
		}
	}

	/** The first one has the purchase and waits for a product; only then the second one asks for the purchase. */
	private List<Answer> inOrder(Supplier<Answer> first, Supplier<Answer> second) {
		return overlapping("SELECT id FROM product FOR UPDATE", first, () -> {
			waitUntilBlocked(1);
			return second.get();
		});
	}

	private Answer modify(int version, String... lines) {
		return put(pedro, purchase, body(version, lines));
	}

	private Answer modifyBoth(int version) {
		return modify(version, line(water, 3, "500.00"), line(soda, 20, "1500.00"));
	}

	private Answer put(Browser person, Long id, String json) {
		return person.send("PUT", PURCHASES + "/" + id + "/lines", json);
	}

	private Answer dispatch(int version) {
		return browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
				PURCHASES + "/" + purchase + "/dispatch", version(version));
	}

	private String body(int version, String... lines) {
		return "{\"version\":" + version + ",\"lines\":[" + String.join(",", lines) + "]}";
	}

	private void assertUnavailable(Answer answer, Long... products) {
		assertThat(answer.error()).isEqualTo("409 PRODUCT_UNAVAILABLE");
		assertThat(answer.body()).containsEntry("data",
				Map.of("productIds", Arrays.stream(products).map(Long::intValue).toList()));
	}

	private void assertModified() {
		assertProducts(UNTOUCHED);
		assertPurchase("SENT|1");
		assertEvents("SENT", "MODIFIED");
		assertAccepted("-", "-");
		assertThat(rows("SELECT concat_ws('|', product_id, requested_quantity) FROM purchase_line ORDER BY id"))
			.containsExactly(join(soda, 20), join(water, 3));
	}

}
