package com.stockempresas.shipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/**
 * Lucía sent 10 waters and 5 packs of chips to the kiosk of Pedro, who counts them. The kiosk already
 * has 4 units of the same water with another name, and it does not have the chips.
 */
class CountShipmentTest extends AbstractApiTest {

	private static final String WATER = "2000000000015";

	private static final String CHIPS = "2000000000039";

	private static final String CANDY = "2000000000022";

	/** What the two companies have while the shipment is on its way. */
	private static final String BEFORE = "WATER|90,CHIPS|45,CHICA|4";

	private Long kiosk;

	private Long pedroId;

	private Browser pedro;

	private Long water;

	private Long chips;

	private Long small;

	private Long shipment;

	private Long waterLine;

	private Long chipsLine;

	@BeforeEach
	void sendAShipment() {
		browser.signIn(EMAIL, PASSWORD);
		kiosk = insertCompany("Kiosco La Esquina", "30999999992");
		jdbc.update("UPDATE company SET type = 'RETAILER', sells_to_companies = false WHERE id = ?", kiosk);
		pedroId = insertUser(kiosk, "pedro@prueba.example", "OPERATOR");
		pedro = signedIn("pedro@prueba.example");
		water = insertProduct(companyId, "WATER", "Agua mineral", WATER, 100);
		chips = insertProduct(companyId, "CHIPS", "Papas fritas", CHIPS, 50);
		small = insertProduct(kiosk, "CHICA", "Agua chica", WATER, 4);
		shipment = dispatch(item(water, 10), item(chips, 5));
		waterLine = lineOf(shipment, water);
		chipsLine = lineOf(shipment, chips);
	}

	@AfterEach
	void stopCreatingFailures() {
		jdbc.execute("DROP FUNCTION IF EXISTS test_failure() CASCADE");
		jdbc.execute("DROP SEQUENCE IF EXISTS test_probe");
	}

	// The water enters in the product with its barcode, whatever its name, and the chips in a new one. It also
	// takes care of the order of the chain: creating before searching would never find the water.
	@Test
	void receivesWhatMatches() {
		var answer = count(everything());

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(pedro.get("/api/v1/shipments/" + shipment).body())
			.containsEntry("status", "RECEIVED")
			.containsEntry("version", 1)
			.containsEntry("actions", List.of());
		assertThat(list(answer, "lines")).extracting(line -> line.get("receivedQuantity")).containsExactly(10, 5);
		assertThat(list(answer, "lines")).extracting(line -> line.get("ownName"))
			.containsExactly("Agua chica", "Papas fritas");
		assertThat(list(answer, "events")).extracting(event -> event.get("type")).containsExactly("DISPATCHED", "RECEIVED");

		assertStock("WATER|90,CHIPS|45,CHICA|14,AUTO-0001|5");
		Long created = productOf("AUTO-0001");
		assertThat(rows("""
				SELECT concat_ws('|', company_id, name, barcode, reserved, price IS NULL, published, version) FROM product
				WHERE id = """ + created)).containsExactly(join(kiosk, "Papas fritas", CHIPS, 0, "t", "f", 0));
		assertThat(rows("""
				SELECT concat_ws('|', product_id, company_id, quantity, resulting_stock, user_id, shipment_id,
				num_nulls(reason, request_key, request_hash)) FROM stock_movement WHERE type = 'SHIPMENT_RECEIVED'
				ORDER BY product_id"""))
			.containsExactlyInAnyOrder(join(small, kiosk, 10, 14, pedroId, shipment, 3),
					join(created, kiosk, 5, 5, pedroId, shipment, 3));
		assertThat(rows("SELECT concat_ws('|', status, version) FROM shipment")).containsExactly("RECEIVED|1");
		assertThat(rows("""
				SELECT concat_ws('|', received_quantity, difference_reason IS NULL, destination_product_id)
				FROM shipment_line ORDER BY origin_product_id"""))
			.containsExactly(join(10, "t", small), join(5, "t", created));
		assertThat(rows("""
				SELECT concat_ws('|', shipment_id, user_id, reason IS NULL, created_at = '%s') FROM shipment_event
				WHERE type = 'RECEIVED'""".formatted(clock.instant())))
			.containsExactly(join(shipment, pedroId, "t", "t"));
		assertCounts("10|-,5|-");
		assertThat(pedro.get("/api/v1/products/" + small + "/movements").response().body())
			.contains("\"type\":\"SHIPMENT_RECEIVED\",\"quantity\":10,\"resultingStock\":14");
	}

	@Test
	void keepsTheCountAndMovesNothingWhenSomethingIsMissing() {
		var answer = count(body(0, line(waterLine, 8, "MISSING"), line(chipsLine, 0, "DAMAGED")));

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).containsEntry("status", "WITH_DIFFERENCES")
			.containsEntry("version", 1)
			.containsEntry("actions", List.of());
		assertThat(list(answer, "lines")).extracting(line -> join(line.get("receivedQuantity"), line.get("differenceReason")))
			.containsExactly("8|MISSING", "0|DAMAGED");
		assertThat(list(answer, "events")).extracting(event -> event.get("type"))
			.containsExactly("DISPATCHED", "COUNTED_WITH_DIFFERENCES");
		assertThat(rows("SELECT concat_ws('|', status, version) FROM shipment")).containsExactly("WITH_DIFFERENCES|1");
		assertThat(rows("""
				SELECT concat_ws('|', received_quantity, difference_reason, destination_product_id IS NULL)
				FROM shipment_line ORDER BY origin_product_id"""))
			.containsExactly("8|MISSING|t", "0|DAMAGED|t");
		assertCounts("8|MISSING,0|DAMAGED");
		assertStock(BEFORE);
		assertThat(received()).isZero();
	}

	// The candy has the lowest barcode and the highest id: the codes follow the barcodes.
	@Test
	void createsTheProductsWithTheNextFreeCodesInOrderOfBarcode() {
		insertProduct(kiosk, "AUTO-0001", "Otro", null, 1);
		insertProduct(kiosk, "AUTO-0003", "Otro más", null, 1);
		insertProduct(companyId, "AUTO-0002", "De otra empresa", null, 1);
		Long candy = insertProduct(companyId, "CANDY", "Caramelos", CANDY, 20);
		Long another = dispatch(item(chips, 5), item(candy, 7));

		var answer = count(pedro, another, body(0, line(lineOf(another, chips), 5, null), line(lineOf(another, candy), 7, null)));

		assertThat(answer.status()).isEqualTo(200);
		assertThat(rows("""
				SELECT concat_ws('|', code, barcode, stock) FROM product
				WHERE company_id = %d AND barcode IS NOT NULL ORDER BY code""".formatted(kiosk)))
			.containsExactly(join("AUTO-0002", CANDY, 7), join("AUTO-0004", CHIPS, 5), join("CHICA", WATER, 4));
	}

	// Now a product needs a barcode to leave, but there are shipments from before that rule.
	@Test
	void createsAProductForALineWithoutABarcode() {
		jdbc.update("UPDATE shipment_line SET barcode = NULL WHERE id = ?", waterLine);
		insertProduct(kiosk, "NONE", "Sin código", null, 3);

		assertThat(count(everything()).status()).isEqualTo(200);

		assertStock("WATER|90,CHIPS|45,CHICA|4,NONE|3,AUTO-0001|5,AUTO-0002|10");
		assertThat(rows("SELECT concat_ws('|', name, barcode IS NULL) FROM product WHERE code = 'AUTO-0002'"))
			.containsExactly("Agua mineral|t");
	}

	// They are two products for the database too. What the receiver sees before counting says the same.
	@Test
	void doesNotMixACodeWithTheSameOneAfterAZero() {
		jdbc.update("UPDATE product SET barcode = '0012345678905' WHERE id = ?", small);
		jdbc.update("UPDATE shipment_line SET barcode = '012345678905' WHERE id = ?", waterLine);
		assertThat(list(pedro.get("/api/v1/shipments/" + shipment), "lines").getFirst()).containsEntry("ownName", null);

		var answer = count(everything());

		assertThat(list(answer, "lines").getFirst()).containsEntry("ownName", "Agua mineral");
		assertStock("WATER|90,CHIPS|45,CHICA|4,AUTO-0001|10,AUTO-0002|5");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			version           | {"lines":[{"lineId":W,"quantity":10},{"lineId":C,"quantity":5}]}
			lines             | {"version":0}
			lines             | {"version":0,"lines":[]}
			lines             | {"version":0,"lines":[{"lineId":W,"quantity":10}]}
			lines             | {"version":0,"lines":[{"lineId":W,"quantity":10},{"lineId":W,"quantity":10}]}
			lines             | {"version":0,"lines":[{"lineId":W,"quantity":10},{"lineId":C,"quantity":5},{"lineId":C,"quantity":5}]}
			lines             | {"version":0,"lines":[{"lineId":W,"quantity":10},{"lineId":C,"quantity":5},{"lineId":O,"quantity":1}]}
			lines             | {"version":0,"lines":[{"lineId":W,"quantity":10},{"lineId":O,"quantity":1}]}
			lines[0]          | {"version":0,"lines":[null]}
			lines[0].lineId   | {"version":0,"lines":[{"quantity":10}]}
			lines[1].quantity | {"version":0,"lines":[{"lineId":W,"quantity":10},{"lineId":C}]}
			lines[0].quantity | {"version":0,"lines":[{"lineId":W,"quantity":-1,"reason":"MISSING"},{"lineId":C,"quantity":5}]}
			lines[0].quantity | {"version":0,"lines":[{"lineId":W,"quantity":9.5,"reason":"MISSING"},{"lineId":C,"quantity":5}]}
			lines[1].quantity | {"version":0,"lines":[{"lineId":W,"quantity":10},{"lineId":C,"quantity":6}]}
			lines[1].reason   | {"version":0,"lines":[{"lineId":W,"quantity":10},{"lineId":C,"quantity":4}]}
			lines[0].reason   | {"version":0,"lines":[{"lineId":W,"quantity":10,"reason":"MISSING"},{"lineId":C,"quantity":5}]}
			lines[0].reason   | {"version":0,"lines":[{"lineId":W,"quantity":8,"reason":"LOST"},{"lineId":C,"quantity":5}]}
			""")
	void namesTheWrongField(String field, String json) {
		Long another = dispatch(item(water, 1));
		String before = stored();

		var answer = count(json.replace("W", "" + waterLine).replace("C", "" + chipsLine).replace("O", "" + lineOf(another, water)));

		assertRejected(answer, field);
		assertThat(stored()).isEqualTo(before);
	}

	// Checking each one of them would keep a processor busy for seconds.
	@Test
	void doesNotLookAtTheLinesWhenThereAreTooMany() {
		assertRejected(count(body(0, Collections.nCopies(10_000, "null").toArray(String[]::new))), "lines");
		assertRejected(count(body(0, Collections.nCopies(101, line(waterLine, 10, null)).toArray(String[]::new))), "lines");
		assertNothingChanged();
	}

	@Test
	void letsOnlyTheReceiverCount() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var marta = signedIn("marta@prueba.example");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");

		assertThat(count(browser, shipment, everything()).error()).isEqualTo("403 NOT_ALLOWED");
		for (Long number : List.of(shipment, 999_999L)) {
			var answer = count(marta, number, everything());
			assertThat(answer.error()).isEqualTo("404 NOT_FOUND");
			assertThat(answer.body()).containsEntry("detail", "No lo encontramos.").containsEntry("data", null);
		}
		assertThat(count(signedIn("platform@prueba.example"), shipment, everything()).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(count(visitor, shipment, everything()).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(pedro.sendWithoutCsrf("POST", "/api/v1/shipments/" + shipment + "/count", everything()).error())
			.isEqualTo("403 INVALID_CSRF");
		assertNothingChanged();
	}

	// It goes before the version, and only who receives gets to know it.
	@Test
	void saysThatTheOtherCompanyIsSuspendedOnlyToTheReceiver() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		var marta = signedIn("marta@prueba.example");
		suspend(companyId);

		assertThat(count(body(7, line(waterLine, 10, null))).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		assertThat(count(marta, shipment, everything()).error()).isEqualTo("404 NOT_FOUND");

		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL");
		suspend(kiosk);
		assertThat(count(browser, shipment, everything()).error()).isEqualTo("403 NOT_ALLOWED");
		assertNothingChanged();
	}

	@Test
	void refusesAnOldVersionBeforeLookingAtTheStatus() {
		assertThat(count(everything()).status()).isEqualTo(200);
		String before = stored();

		assertThat(count(everything()).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(count(body(1, line(waterLine, 10, null), line(chipsLine, 5, null))).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(count(browser, shipment, everything()).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(stored()).isEqualTo(before);
	}

	// The status goes before the lines: the data is not even looked at.
	@ParameterizedTest
	@ValueSource(strings = { "WITH_DIFFERENCES", "RECEIVED", "REJECTED", "CANCELLED" })
	void countsOnlyWhatIsOnItsWay(String status) {
		jdbc.update("UPDATE shipment SET status = ?", status);
		String before = stored();

		assertThat(count(everything()).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(count(body(0, line(waterLine, 99, null))).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(stored()).isEqualTo(before);
	}

	// The probe is a sequence because a rollback does not undo it: it keeps what the transaction saw.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			INSERT ON stock_movement | NEW.quantity = 5 | SELECT count(*) FROM stock_movement WHERE type = 'SHIPMENT_RECEIVED' | 1
			INSERT ON shipment_event | true             | SELECT sum(stock) FROM product WHERE code IN ('CHICA', 'AUTO-0001')  | 19
			INSERT ON shipment_count | NEW.quantity = 5 | SELECT count(*) FROM shipment_event WHERE type = 'RECEIVED'          | 1
			""")
	void leavesNoTraceWhenAStepFails(String when, String condition, String seen, int expected) {
		jdbc.execute("CREATE SEQUENCE test_probe");
		failing(when, "IF %s THEN PERFORM setval('test_probe', (%s)); RAISE EXCEPTION 'test failure'; END IF;"
			.formatted(condition, seen));

		assertThat(count(everything()).error()).isEqualTo("500 UNEXPECTED_ERROR");

		assertThat(rows("SELECT last_value::text FROM test_probe")).containsExactly("" + expected);
		assertNothingChanged();
		jdbc.execute("DROP FUNCTION test_failure() CASCADE");
		assertThat(count(everything()).status()).isEqualTo(200);
		assertStock("WATER|90,CHIPS|45,CHICA|14,AUTO-0001|5");
	}

	@Test
	void receivesOnceWhenTwoPeopleCountAtOnce() {
		insertUser(kiosk, "ana@prueba.example", "OPERATOR");
		var ana = signedIn("ana@prueba.example");

		var answers = overlapping("SELECT id FROM shipment FOR UPDATE", () -> count(everything()),
				() -> count(ana, shipment, body(0, line(waterLine, 8, "MISSING"), line(chipsLine, 5, null))));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(200, 409);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
		boolean matched = answers.getFirst().status() == 200;
		assertStock(matched ? "WATER|90,CHIPS|45,CHICA|14,AUTO-0001|5" : BEFORE);
		assertThat(received()).isEqualTo(matched ? 2 : 0);
		assertCounts(matched ? "10|-,5|-" : "8|MISSING,5|-");
	}

	// The lock lets both search, and holds both when they create. The one that loses starts again and finds it.
	@Test
	void createsOneProductWhenTwoShipmentsBringItAtOnce() {
		Long another = dispatch(item(chips, 7));
		String seven = body(0, line(lineOf(another, chips), 7, null));

		var answers = overlapping("LOCK TABLE product IN SHARE MODE", () -> count(body(0, line(waterLine, 10, null),
				line(chipsLine, 5, null))), () -> count(pedro, another, seven));

		assertThat(answers).extracting(Answer::status).containsExactly(200, 200);
		assertStock("WATER|90,CHIPS|38,CHICA|14,AUTO-0001|12");
		assertThat(received()).isEqualTo(3);
		assertThat(rows("SELECT DISTINCT status FROM shipment")).containsExactly("RECEIVED");
	}

	// They are different products, but both want to be AUTO-0001.
	@Test
	void givesTwoCodesWhenTwoShipmentsCreateDifferentProductsAtOnce() {
		Long candy = insertProduct(companyId, "CANDY", "Caramelos", CANDY, 20);
		Long another = dispatch(item(candy, 7));

		var answers = overlapping("LOCK TABLE product IN SHARE MODE", () -> count(everything()),
				() -> count(pedro, another, body(0, line(lineOf(another, candy), 7, null))));

		assertThat(answers).extracting(Answer::status).containsExactly(200, 200);
		assertThat(rows("SELECT concat_ws('|', barcode, stock) FROM product WHERE code LIKE 'AUTO-%' ORDER BY barcode"))
			.containsExactly(CANDY + "|7", CHIPS + "|5");
		assertThat(rows("SELECT code FROM product WHERE code LIKE 'AUTO-%' ORDER BY code"))
			.containsExactly("AUTO-0001", "AUTO-0002");
	}

	@Test
	void createsTheProductWhenItsBarcodeIsRemovedWhileItIsReceived() {
		var answer = overlapping("UPDATE product SET barcode = NULL WHERE id = " + small, () -> count(everything())).getFirst();

		assertThat(answer.status()).isEqualTo(200);
		assertStock("WATER|90,CHIPS|45,CHICA|4,AUTO-0001|10,AUTO-0002|5");
	}

	// It is not there when it is searched, and it is when it is created: the second time it is found.
	@Test
	void findsTheProductWhoseBarcodeIsLoadedWhileItIsReceived() {
		Long bags = insertProduct(kiosk, "BAGS", "Papas", null, 1);

		var answer = overlapping("UPDATE product SET barcode = '%s' WHERE id = %d".formatted(CHIPS, bags),
				() -> count(everything()))
			.getFirst();

		assertThat(answer.status()).isEqualTo(200);
		assertStock("WATER|90,CHIPS|45,CHICA|14,BAGS|6");
		assertThat(received()).isEqualTo(2);
	}

	@Test
	void answersBusyAfterThreeAttempts() {
		jdbc.execute("CREATE SEQUENCE test_probe");
		failing("INSERT ON product", """
				PERFORM nextval('test_probe'); RAISE unique_violation USING MESSAGE =
				'duplicate key value violates unique constraint "product_company_id_barcode_key"';""");

		assertThat(count(everything()).error()).isEqualTo("503 BUSY");

		assertThat(rows("SELECT last_value::text FROM test_probe")).containsExactly("3");
		assertNothingChanged();
	}

	@Test
	void answersBusyWhenTheShipmentIsNotReleased(@Autowired TransactionTemplate transaction) {
		var answer = transaction.execute(status -> {
			jdbc.queryForList("SELECT id FROM shipment FOR UPDATE");
			return CompletableFuture.supplyAsync(() -> count(everything())).orTimeout(12, TimeUnit.SECONDS).join();
		});

		assertThat(answer.error()).isEqualTo("503 BUSY");
		assertNothingChanged();
	}

	// CHICA has the lowest id, but it is after the bottle both on disk, because of the last update, and by
	// barcode. Without the order, the bottle would be locked first.
	@Test
	void locksTheProductsByIdWhateverTheirPlace(@Autowired TransactionTemplate transaction) {
		jdbc.update("UPDATE product SET barcode = ? WHERE id = ?", CHIPS, small);
		Long bottle = insertProduct(kiosk, "BOTTLE", "Botella", WATER, 1);
		jdbc.update("UPDATE product SET price = 1 WHERE id = ?", small);

		var answer = transaction.execute(status -> {
			jdbc.queryForList("SELECT id FROM product WHERE id = ? FOR UPDATE", small);
			var running = CompletableFuture.supplyAsync(() -> count(everything()));
			waitUntilBlocked(1);
			assertThat(rows("SELECT code FROM product WHERE id = " + bottle + " FOR UPDATE SKIP LOCKED")).containsExactly("BOTTLE");
			return running;
		}).join();

		assertThat(answer.status()).isEqualTo(200);
		assertStock("WATER|90,CHIPS|45,CHICA|9,BOTTLE|11");
	}

	// Half of the products exist and half are created. Taking the next ids is not a search.
	@Test
	void searchesTheSameForTwoAndForFiftyLines(CapturedOutput output, @Autowired LoggingSystem logging) {
		String[] items = new String[50];
		for (int number = 0; number < 50; number++) {
			String barcode = "77900000" + (1000 + number);
			items[number] = item(insertProduct(companyId, "P-" + number, "Producto", barcode, 5), 1);
			if (number % 2 == 0) {
				insertProduct(kiosk, "K-" + number, "Propio", barcode, 0);
			}
		}
		Long large = dispatch(items);
		String fifty = body(0, rows("SELECT id::text FROM shipment_line WHERE shipment_id = " + large).stream()
			.map(id -> line(Long.valueOf(id), 1, null))
			.toArray(String[]::new));

		logging.setLogLevel("org.hibernate.SQL", LogLevel.DEBUG);
		try {
			int start = output.toString().length();
			assertThat(count(everything()).status()).isEqualTo(200);
			int middle = output.toString().length();
			assertThat(count(pedro, large, fifty).status()).isEqualTo(200);

			long two = searches(output.toString().substring(start, middle));
			assertThat(two).isPositive();
			assertThat(searches(output.toString().substring(middle))).isEqualTo(two);
		}
		finally {
			logging.setLogLevel("org.hibernate.SQL", null);
		}
		assertThat(received()).isEqualTo(52);
	}

	private long searches(String log) {
		return log.lines().filter(line -> line.contains("org.hibernate.SQL") && line.contains(": select ")
				&& !line.contains("nextval")).count();
	}

	private void failing(String when, String what) {
		jdbc.execute("CREATE FUNCTION test_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN " + what
				+ " RETURN NEW; END $$");
		jdbc.execute("CREATE TRIGGER test_failure BEFORE " + when + " FOR EACH ROW EXECUTE FUNCTION test_failure()");
	}

	private Long dispatch(String... items) {
		var answer = browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", "/api/v1/shipments",
				"{\"destinationId\":" + kiosk + ",\"lines\":[" + String.join(",", items) + "]}");
		assertThat(answer.status()).isEqualTo(201);
		return ((Number) answer.body().get("id")).longValue();
	}

	private String item(Long product, int quantity) {
		return "{\"productId\":" + product + ",\"quantity\":" + quantity + "}";
	}

	private Answer count(String json) {
		return count(pedro, shipment, json);
	}

	private Answer count(Browser person, Long id, String json) {
		return person.send("POST", "/api/v1/shipments/" + id + "/count", json);
	}

	private String everything() {
		return body(0, line(chipsLine, 5, null), line(waterLine, 10, null));
	}

	private String body(int version, String... lines) {
		return "{\"version\":" + version + ",\"lines\":[" + String.join(",", lines) + "]}";
	}

	private String line(Long id, int quantity, String reason) {
		return "{\"lineId\":" + id + ",\"quantity\":" + quantity
				+ (reason == null ? "" : ",\"reason\":\"" + reason + "\"") + "}";
	}

	private Long lineOf(Long shipment, Long product) {
		return jdbc.queryForObject("SELECT id FROM shipment_line WHERE shipment_id = ? AND origin_product_id = ?", Long.class,
				shipment, product);
	}

	private Long productOf(String code) {
		return jdbc.queryForObject("SELECT id FROM product WHERE code = ?", Long.class, code);
	}

	private Long insertProduct(Long company, String code, String name, String barcode, int stock) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock) VALUES (?, ?, ?, ?, ?) RETURNING id
				""", Long.class, company, code, name, barcode, stock);
	}

	private void suspend(Long company) {
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", company);
	}

	private Browser signedIn(String email) {
		var another = new Browser(port);
		assertThat(another.signIn(email, PASSWORD).status()).isEqualTo(200);
		return another;
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> list(Answer answer, String field) {
		return (List<Map<String, Object>>) answer.body().get(field);
	}

	private void assertRejected(Answer answer, String field) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(list(answer, "errors")).extracting(error -> error.get("field")).containsExactly(field);
	}

	private void assertNothingChanged() {
		assertStock(BEFORE);
		assertThat(received()).isZero();
		assertThat(rows("SELECT concat_ws('|', status, version) FROM shipment")).containsExactly("IN_TRANSIT|0");
		assertThat(rows("SELECT type FROM shipment_event")).containsExactly("DISPATCHED");
		assertThat(rows("SELECT id::text FROM shipment_line WHERE num_nulls(received_quantity, destination_product_id) < 2"))
			.isEmpty();
		assertThat(rows("SELECT line_id::text FROM shipment_count")).isEmpty();
	}

	/** Code and stock of every product of both companies. The ones created while testing go last, by code. */
	private void assertStock(String expected) {
		assertThat(rows("SELECT concat_ws('|', code, stock) FROM product ORDER BY code LIKE 'AUTO-%', "
				+ "CASE WHEN code LIKE 'AUTO-%' THEN code END, id"))
			.containsExactly(expected.split(","));
	}

	/** Quantity and reason of each line, in order. */
	private void assertCounts(String expected) {
		assertThat(rows("""
				SELECT concat_ws('|', quantity, coalesce(c.reason, '-')) FROM shipment_count c
				JOIN shipment_event e ON e.id = event_id AND e.shipment_id = c.shipment_id
				WHERE e.type <> 'DISPATCHED' ORDER BY line_id"""))
			.containsExactly(expected.split(","));
	}

	private int received() {
		return jdbc.queryForObject("SELECT count(*) FROM stock_movement WHERE type = 'SHIPMENT_RECEIVED'", Integer.class);
	}

	/** Everything that a refused count must not change. */
	private String stored() {
		return rows("""
				SELECT concat((SELECT string_agg(s::text, ',' ORDER BY id) FROM shipment s),
				(SELECT string_agg(l::text, ',' ORDER BY id) FROM shipment_line l),
				(SELECT string_agg(e::text, ',' ORDER BY id) FROM shipment_event e),
				(SELECT string_agg(c::text, ',' ORDER BY event_id, line_id) FROM shipment_count c),
				(SELECT string_agg(m::text, ',' ORDER BY id) FROM stock_movement m),
				(SELECT string_agg(p::text, ',' ORDER BY id) FROM product p))""").getFirst();
	}

	private List<String> rows(String sql) {
		return jdbc.queryForList(sql, String.class);
	}

	private String join(Object... values) {
		return Arrays.stream(values).map(String::valueOf).collect(Collectors.joining("|"));
	}

}
