package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

class SendPurchaseTest extends AbstractPurchaseTest {

	private static final String KEY = "7c1f0b52-6d0e-4d0b-9a55-0c9f5b1c2f11";

	@Autowired
	private DataSource dataSource;

	@Test
	void savesThePurchaseWithoutTouchingTheStock() {
		// More than what is available: whoever sells decides that when answering.
		var answer = send(KEY, body(companyId, line(chips, 5, "700.00"), line(soda, 200, "1500.00")));

		assertThat(answer.status()).isEqualTo(201);
		var body = answer.body();
		var lines = list(body, "lines");
		var events = list(body, "events");
		assertThat(body).isEqualTo(map("id", body.get("id"), "side", "BOUGHT", "buyer", "Kiosco La Esquina", "supplier",
				"Distribuidora de prueba", "supplierId", companyId.intValue(), "status", "SENT", "shipment", null, "total",
				303500.0, "createdAt", clock.instant().toString(), "version", 0, "actions", List.of("cancel", "lines"), "lines", lines,
				"events", events));
		assertThat(lines).containsExactly(
				map("id", lines.getFirst().get("id"), "productId", soda.intValue(), "name", "Gaseosa", "barcode",
						"2000000000015", "unitPrice", 1500.0, "requestedQuantity", 200, "acceptedQuantity", null, "stock", null,
						"available", null),
				map("id", lines.getLast().get("id"), "productId", chips.intValue(), "name", "Papas fritas", "barcode", null,
						"unitPrice", 700.0, "requestedQuantity", 5, "acceptedQuantity", null, "stock", null, "available", null));
		assertThat(events).containsExactly(map("id", events.getFirst().get("id"), "type", "SENT", "user", "Pedro Prueba",
				"reason", null, "createdAt", clock.instant().toString()));

		assertThat(rows("""
				SELECT concat_ws('|', id, buyer_id, supplier_id, status, request_key, length(request_hash), version)
				FROM purchase WHERE created_at = '%s'""".formatted(clock.instant())))
			.containsExactly(join(body.get("id"), kiosk, companyId, "SENT", KEY, 64, 0));
		assertThat(rows("""
				SELECT concat_ws('|', id, purchase_id, supplier_id, product_id, name, coalesce(barcode, '-'), unit_price,
				requested_quantity, accepted_quantity IS NULL) FROM purchase_line ORDER BY id"""))
			.containsExactly(
					join(lines.getFirst().get("id"), body.get("id"), companyId, soda, "Gaseosa", "2000000000015", "1500.00", 200,
							"t"),
					join(lines.getLast().get("id"), body.get("id"), companyId, chips, "Papas fritas", "-", "700.00", 5, "t"));
		assertThat(rows("""
				SELECT concat_ws('|', id, purchase_id, type, user_id, reason IS NULL) FROM purchase_event
				WHERE created_at = '%s'""".formatted(clock.instant())))
			.containsExactly(join(events.getFirst().get("id"), body.get("id"), "SENT", pedroId, "t"));
		assertProducts(FULL_STOCK);
		assertThat(rows("SELECT id::text FROM stock_movement")).isEmpty();
	}

	@Test
	void namesEveryPriceThatChangedAndSavesNothing() {
		jdbc.update("UPDATE product SET price = 1650 WHERE id = ?", soda);

		var one = send(KEY, twoProducts());
		assertThat(one.error()).isEqualTo("409 PRICE_CHANGED");
		assertThat(one.body()).containsEntry("detail", "Cambió el precio de un producto.")
			.containsEntry("data", Map.of("prices", List.of(price(soda, 1500.0, 1650.0))));

		jdbc.update("UPDATE product SET price = 699.99 WHERE id = ?", chips);
		var both = send(KEY, body(companyId, line(chips, 5, "700.00"), line(soda, 10, "1500.00")));
		assertThat(both.error()).isEqualTo("409 PRICE_CHANGED");
		assertThat(both.body()).containsEntry("data",
				Map.of("prices", List.of(price(soda, 1500.0, 1650.0), price(chips, 700.0, 699.99))));
		assertNothingSaved();

		// The same key works once the person accepts the new prices: nothing was saved with it.
		assertThat(send(KEY, body(companyId, line(soda, 10, "1650"), line(chips, 5, "699.99"))).status()).isEqualTo(201);
	}

	@ParameterizedTest
	@CsvSource({ "1500, 700", "1500.00, 700.0", "1500.0, 7e2" })
	void comparesThePricesByTheirValue(String sodaPrice, String chipsPrice) {
		var answer = send(KEY, body(companyId, line(soda, 10, sodaPrice), line(chips, 5, chipsPrice)));

		assertThat(answer.status()).isEqualTo(201);
		assertThat(answer.body()).containsEntry("total", 18500.0);
		// Neither is it another content for the key.
		assertThat(send(KEY, twoProducts()).body()).isEqualTo(answer.body());
		assertThat(rows("SELECT unit_price::text FROM purchase_line ORDER BY id")).containsExactly("1500.00", "700.00");
		assertThat(counts()).isEqualTo("1|2|1");
	}

	@Test
	void answersTheSameForEveryProductThatIsNotForSale() {
		Long hidden = insertProduct(companyId, "HIDDEN", "Sin publicar", null, 10, "5.00", false);
		Long theirs = insertProduct(insertSupplier("Mayorista Norte", "30999999993"), "THEIRS", "Ajeno", null, 10, "5.00", true);
		Long own = insertProduct(kiosk, "OWN", "Propio", null, 10, "5.00", true);

		for (Long product : List.of(hidden, theirs, own, 999_999L)) {
			var answer = send(KEY, body(companyId, line(soda, 1, "1500.00"), line(product, 1, "1.00")));
			assertUnavailable(answer, product);
		}
		// All of them at once, and before looking at the prices.
		assertUnavailable(send(KEY, body(companyId, line(999_999L, 1, "1"), line(theirs, 1, "1"), line(soda, 1, "1"),
				line(hidden, 1, "1"))), hidden, theirs, 999_999L);
		assertNothingSaved();
	}

	@Test
	void refusesToBuyFromItselfOrFromWhoDoesNotSell() {
		Long store = insertSupplier("Almacén Don Pepe", "30999999993");
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", store);
		jdbc.update("UPDATE company SET sells_to_companies = true WHERE id = ?", kiosk);

		assertRejected(send(KEY, body(kiosk, line(soda, 1, "1500.00"))), "supplierId");
		assertRejected(send(KEY, body(store, line(soda, 1, "1500.00"))), "supplierId");
		assertNothingSaved();
	}

	@Test
	void answersTheSameForEverySupplierThatIsNotVisible() {
		Long unconfirmed = insertCompany("Sin confirmar", "30999999993");
		Long suspended = insertSupplier("Suspendida", "30999999994");
		suspend(suspended);

		for (Long supplier : List.of(999_999L, unconfirmed, suspended)) {
			assertNotFound(send(KEY, body(supplier, line(soda, 1, "1500.00"))));
		}
		assertNothingSaved();
	}

	@Test
	void repeatsTheAnswerWhateverHappenedAfter() {
		var first = send(KEY, twoProducts());
		assertThat(first.status()).isEqualTo(201);
		jdbc.update("UPDATE product SET price = 1, published = false, name = 'Otra'");
		suspend(companyId);

		var second = send(KEY.toUpperCase(), body(companyId, line(chips, 5, "700"), line(soda, 10, "1500")));

		assertThat(second.status()).isEqualTo(201);
		// Nothing can be done with a suspended company.
		assertThat(first.body()).containsEntry("actions", List.of("cancel", "lines"));
		assertThat(second.response().body())
			.isEqualTo(first.response().body().replace("\"actions\":[\"cancel\",\"lines\"]", "\"actions\":[]"));
		assertThat(counts()).isEqualTo("1|2|1");
	}

	@Test
	void refusesAKeyThatWasUsedForSomethingElse() {
		Long another = insertSupplier("Mayorista Norte", "30999999993");
		insertUser(kiosk, "ana@prueba.example", "OPERATOR");
		assertThat(send(KEY, twoProducts()).status()).isEqualTo(201);

		for (String json : List.of(body(companyId, line(soda, 10, "1500.00")),
				body(companyId, line(soda, 10, "1500.00"), line(chips, 6, "700.00")),
				body(companyId, line(soda, 10, "1500.00"), line(chips, 5, "700.01")),
				body(another, line(soda, 10, "1500.00"), line(chips, 5, "700.00")))) {
			assertThat(send(KEY, json).error()).isEqualTo("422 KEY_REUSED");
		}
		assertThat(send(signedIn("ana@prueba.example"), KEY, twoProducts()).error()).isEqualTo("422 KEY_REUSED");
		assertThat(counts()).isEqualTo("1|2|1");
	}

	@Test
	void letsTwoCompaniesUseTheSameKey() {
		insertUser(insertSupplier("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "OPERATOR");
		var first = send(KEY, twoProducts());

		var second = send(signedIn("marta@prueba.example"), KEY, twoProducts());

		assertThat(second.status()).isEqualTo(201);
		assertThat(second.body().get("id")).isNotEqualTo(first.body().get("id"));
		assertThat(counts()).isEqualTo("2|4|2");
	}

	@Test
	void createsOnePurchaseWhenTheSameKeyArrivesTwiceAtOnce() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> send(KEY, twoProducts()),
				() -> send(KEY, twoProducts()));

		assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
		assertThat(answers.getFirst().body()).isEqualTo(answers.getLast().body());
		assertThat(counts()).isEqualTo("1|2|1");
	}

	@Test
	void refusesADifferentPurchaseWithTheSameKeyAtOnce() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE",
				() -> send(KEY, body(companyId, line(soda, 10, "1500.00"))),
				() -> send(KEY, body(companyId, line(soda, 20, "1500.00"))));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 422);
		assertThat(rows("SELECT requested_quantity::text FROM purchase_line"))
			.containsExactly(answers.getFirst().status() == 201 ? "10" : "20");
		assertThat(counts()).isEqualTo("1|1|1");
	}

	// The probe is a sequence because a rollback does not undo it: it keeps what the transaction saw.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			purchase_line  | NEW.product_id = (SELECT max(id) FROM product) | purchase_line | 1
			purchase_event | true                                           | purchase_line | 2
			""")
	void leavesNoTraceWhenAStepFails(String table, String condition, String seen, int expected) {
		jdbc.execute("CREATE SEQUENCE test_probe");
		jdbc.execute("""
				CREATE FUNCTION test_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
				IF %s THEN PERFORM setval('test_probe', (SELECT count(*) FROM %s)); RAISE EXCEPTION 'test failure'; END IF;
				RETURN NEW; END $$""".formatted(condition, seen));
		jdbc.execute("CREATE TRIGGER test_failure BEFORE INSERT ON " + table
				+ " FOR EACH ROW EXECUTE FUNCTION test_failure()");
		try {
			assertThat(send(KEY, twoProducts()).error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertThat(rows("SELECT last_value::text FROM test_probe")).containsExactly("" + expected);
			assertNothingSaved();
		}
		finally {
			jdbc.execute("DROP FUNCTION test_failure() CASCADE");
			jdbc.execute("DROP SEQUENCE test_probe");
		}
		assertThat(send(KEY, twoProducts()).status()).isEqualTo(201);
	}

	// What it protects is the limit of 5 seconds and the answer. FOR UPDATE is stronger than the lock of a sale:
	// it is here only to make the purchase wait.
	@Test
	void answersBusyWhenAProductIsNotReleased() throws SQLException {
		try (var other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			other.createStatement().execute("SELECT 1 FROM product WHERE id = " + chips + " FOR UPDATE");
			long start = System.nanoTime();
			// Without a limit in the server, this wait would never end.
			var answer = CompletableFuture.supplyAsync(() -> send(KEY, twoProducts())).orTimeout(12, TimeUnit.SECONDS).join();
			assertThat(answer.error()).isEqualTo("503 BUSY");
			assertThat((System.nanoTime() - start) / 1e9).isBetween(4.0, 6.5);
		}
		assertNothingSaved();
		assertThat(send(KEY, twoProducts()).status()).isEqualTo(201);
	}

	// The same lock and update that Hibernate sends for a sale. Neither stops the foreign key of a line.
	@Test
	void doesNotWaitForASaleOfTheSameProduct() throws SQLException {
		try (var sale = dataSource.getConnection()) {
			sale.setAutoCommit(false);
			sale.createStatement().execute("SELECT 1 FROM product WHERE id = " + chips + " FOR NO KEY UPDATE");
			sale.createStatement().execute("""
					UPDATE product SET stock = stock - 1, code = code, barcode = barcode, company_id = company_id
					WHERE id = """ + " " + chips);

			assertThat(send(KEY, twoProducts()).status()).isEqualTo(201);
			assertThat(counts()).isEqualTo("1|2|1");
			sale.rollback();
		}
	}

	@Test
	void letsAnyPersonOfACompanyBuy() {
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");

		assertThat(send(visitor, KEY, twoProducts()).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(send(signedIn("platform@prueba.example"), KEY, twoProducts()).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(pedro.sendWithoutCsrf("POST", PURCHASES, twoProducts()).error()).isEqualTo("403 INVALID_CSRF");
		assertNothingSaved();
		assertThat(send(KEY, twoProducts()).status()).isEqualTo(201);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			supplierId         | {"lines":[{"productId":S,"quantity":1,"seenPrice":1500}]}
			supplierId         | {"supplierId":"abc","lines":[{"productId":S,"quantity":1,"seenPrice":1500}]}
			lines              | {"supplierId":D}
			lines              | {"supplierId":D,"lines":[]}
			lines              | {"supplierId":D,"lines":[{"productId":S,"quantity":1,"seenPrice":1500},{"productId":S,"quantity":2,"seenPrice":1500}]}
			lines[0]           | {"supplierId":D,"lines":[null]}
			lines[0].productId | {"supplierId":D,"lines":[{"quantity":1,"seenPrice":1500}]}
			lines[0].quantity  | {"supplierId":D,"lines":[{"productId":S,"seenPrice":1500}]}
			lines[0].quantity  | {"supplierId":D,"lines":[{"productId":S,"quantity":0,"seenPrice":1500}]}
			lines[0].quantity  | {"supplierId":D,"lines":[{"productId":S,"quantity":1.5,"seenPrice":1500}]}
			lines[0].quantity  | {"supplierId":D,"lines":[{"productId":S,"quantity":1000001,"seenPrice":1500}]}
			lines[0].seenPrice | {"supplierId":D,"lines":[{"productId":S,"quantity":1}]}
			lines[0].seenPrice | {"supplierId":D,"lines":[{"productId":S,"quantity":1,"seenPrice":0}]}
			lines[0].seenPrice | {"supplierId":D,"lines":[{"productId":S,"quantity":1,"seenPrice":1500.001}]}
			lines[0].seenPrice | {"supplierId":D,"lines":[{"productId":S,"quantity":1,"seenPrice":1e999999999}]}
			lines[0].seenPrice | {"supplierId":D,"lines":[{"productId":S,"quantity":1,"seenPrice":"abc"}]}
			""")
	void namesTheWrongField(String field, String json) {
		assertRejected(send(KEY, json.replace("D", "" + companyId).replace("S", "" + soda)), field);
		assertNothingSaved();
	}

	@Test
	void asksForAValidKey() {
		assertRejected(pedro.send("POST", PURCHASES, twoProducts()), "Idempotency-Key");
		assertRejected(send("1-1-1-1-1", twoProducts()), "Idempotency-Key");
		assertNothingSaved();
	}

	@Test
	void takesUpToAHundredProducts() {
		var lines = LongStream.rangeClosed(1, 100)
			.mapToObj(number -> insertProduct(companyId, "P-" + number, "Producto", null, 0, "1.00", true))
			.map(product -> line(product, 1, "1.00"))
			.toArray(String[]::new);

		assertRejected(send(KEY, body(companyId, String.join(",", lines), line(soda, 1, "1500.00"))), "lines");
		// Too many are refused before looking at any of them.
		assertRejected(send(KEY, body(companyId, String.join(",", Collections.nCopies(12_000, "null")))), "lines");
		assertThat(counts()).isEqualTo("0|0|0");

		assertThat(send(KEY, body(companyId, lines)).body()).containsEntry("total", 100.0);
		assertThat(counts()).isEqualTo("1|100|1");
	}

	@Test
	void ignoresTheDataThatTheScreenCannotDecide() {
		var answer = send(KEY, """
				{"supplierId":%d,"buyerId":%d,"status":"ACCEPTED","total":1,"lines":[{"productId":%d,"quantity":10,
				"seenPrice":1500,"unitPrice":1,"name":"Otro","acceptedQuantity":3}]}""".formatted(companyId, companyId, soda));

		assertThat(answer.body()).containsEntry("status", "SENT").containsEntry("total", 15000.0);
		assertThat(rows("SELECT concat_ws('|', buyer_id, status) FROM purchase")).containsExactly(join(kiosk, "SENT"));
		assertThat(rows("SELECT concat_ws('|', name, unit_price, accepted_quantity) FROM purchase_line"))
			.containsExactly("Gaseosa|1500.00");
	}

	private Answer send(String key, String json) {
		return send(pedro, key, json);
	}

	private Answer send(Browser person, String key, String json) {
		return person.sendWithHeader("Idempotency-Key", key, "POST", PURCHASES, json);
	}

	private String twoProducts() {
		return body(companyId, line(soda, 10, "1500.00"), line(chips, 5, "700.00"));
	}

	private String body(Long supplier, String... lines) {
		return "{\"supplierId\":" + supplier + ",\"lines\":[" + String.join(",", lines) + "]}";
	}

	private String line(Long product, int quantity, String seenPrice) {
		return "{\"productId\":%d,\"quantity\":%d,\"seenPrice\":%s}".formatted(product, quantity, seenPrice);
	}

	private Map<String, Object> price(Long product, double seen, double current) {
		return Map.of("productId", product.intValue(), "seenPrice", seen, "currentPrice", current);
	}

	private Long insertSupplier(String name, String cuit) {
		Long id = insertCompany(name, cuit);
		insertUser(id, UUID.randomUUID() + "@prueba.example", "ADMIN");
		return id;
	}

	private void assertUnavailable(Answer answer, Long... products) {
		assertThat(answer.error()).isEqualTo("409 PRODUCT_UNAVAILABLE");
		assertThat(answer.body()).containsEntry("detail", "Un producto ya no está a la venta.")
			.containsEntry("data", Map.of("productIds", Arrays.stream(products).map(Long::intValue).toList()));
	}

	private void assertNothingSaved() {
		assertThat(counts()).isEqualTo("0|0|0");
		assertThat(rows("SELECT concat_ws('|', code, stock, reserved, version) FROM product WHERE company_id = %d AND code IN ('SODA', 'CHIPS') ORDER BY id"
			.formatted(companyId))).containsExactly(FULL_STOCK.split(","));
	}

	/** Purchases, lines and events. */
	private String counts() {
		return rows("""
				SELECT concat_ws('|', (SELECT count(*) FROM purchase), (SELECT count(*) FROM purchase_line),
				(SELECT count(*) FROM purchase_event))""").getFirst();
	}

}
