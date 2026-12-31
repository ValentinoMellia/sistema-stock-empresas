package com.stockempresas.shipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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

/** Lucía sent 10 waters and 5 packs of chips to the kiosk of Pedro, who does not take them. */
class RejectShipmentTest extends AbstractApiTest {

	private static final String WATER = "2000000000015";

	private static final String CHIPS = "2000000000039";

	private static final String REASON = "No lo pedimos";

	/** What the two companies have while the shipment is on its way. */
	private static final String BEFORE = "WATER|90,CHIPS|45,CHICA|4";

	private static final String RETURNED = "WATER|100,CHIPS|50,CHICA|4";

	private Long kiosk;

	private Long pedroId;

	private Browser pedro;

	private Long water;

	private Long chips;

	private Long shipment;

	@BeforeEach
	void sendAShipment() {
		browser.signIn(EMAIL, PASSWORD);
		kiosk = insertCompany("Kiosco La Esquina", "30999999992");
		jdbc.update("UPDATE company SET type = 'RETAILER', sells_to_companies = false WHERE id = ?", kiosk);
		pedroId = insertUser(kiosk, "pedro@prueba.example", "OPERATOR");
		pedro = signedIn("pedro@prueba.example");
		water = insertProduct(companyId, "WATER", "Agua mineral", WATER, 100);
		chips = insertProduct(companyId, "CHIPS", "Papas fritas", CHIPS, 50);
		insertProduct(kiosk, "CHICA", "Agua chica", WATER, 4);
		shipment = dispatch(item(water, 10), item(chips, 5));
	}

	@AfterEach
	void stopCreatingFailures() {
		jdbc.execute("DROP FUNCTION IF EXISTS test_failure() CASCADE");
		jdbc.execute("DROP SEQUENCE IF EXISTS test_probe");
	}

	@Test
	void givesEverythingBackToTheSender() {
		jdbc.update("UPDATE product SET reserved = 3 WHERE id = ?", water);

		var answer = reject(body(0, REASON));

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(pedro.get("/api/v1/shipments/" + shipment).body())
			.containsEntry("status", "REJECTED")
			.containsEntry("version", 1)
			.containsEntry("actions", List.of());
		for (Browser person : List.of(pedro, browser)) {
			assertThat(list(person.get("/api/v1/shipments/" + shipment), "events"))
				.extracting(event -> join(event.get("type"), event.get("reason")))
				.containsExactly("DISPATCHED|null", "REJECTED|" + REASON);
		}

		assertStock(RETURNED);
		assertThat(rows("SELECT reserved::text FROM product WHERE id = " + water)).containsExactly("3");
		assertThat(rows("""
				SELECT concat_ws('|', product_id, company_id, quantity, resulting_stock, user_id, shipment_id,
				num_nulls(reason, request_key, request_hash), created_at = '%s') FROM stock_movement
				WHERE type = 'SHIPMENT_RETURNED' ORDER BY product_id""".formatted(clock.instant())))
			.containsExactly(join(water, companyId, 10, 100, pedroId, shipment, 3, "t"),
					join(chips, companyId, 5, 50, pedroId, shipment, 3, "t"));
		assertThat(rows("""
				SELECT concat_ws('|', shipment_id, user_id, reason, created_at = '%s') FROM shipment_event
				WHERE type = 'REJECTED'""".formatted(clock.instant())))
			.containsExactly(join(shipment, pedroId, REASON, "t"));
		assertThat(rows("SELECT concat_ws('|', status, version) FROM shipment")).containsExactly("REJECTED|1");
		assertThat(rows("""
				SELECT id::text FROM shipment_line WHERE num_nulls(received_quantity, difference_reason,
				destination_product_id) < 3""")).isEmpty();
		assertThat(browser.get("/api/v1/products/" + water + "/movements").response().body())
			.contains("\"type\":\"SHIPMENT_RETURNED\",\"quantity\":10,\"resultingStock\":100");
	}

	// Lucía sent the water and Pedro gave it back: she reads her own name, and of him only his company.
	@Test
	void namesOnlyTheCompanyOfWhoRejectedInTheHistoryOfTheSender() {
		jdbc.update("UPDATE app_user SET name = 'Pedro Prueba' WHERE id = ?", pedroId);
		assertThat(reject(body(0, REASON)).status()).isEqualTo(200);

		var history = browser.get("/api/v1/products/" + water + "/movements");

		assertThat(list(history, "content"))
			.extracting(row -> join(row.get("type"), row.get("user"), row.get("otherCompany")))
			.containsExactly("SHIPMENT_RETURNED|null|Kiosco La Esquina", "SHIPMENT_DISPATCHED|Lucía Prueba|null");
		assertThat(history.response().body()).doesNotContain("Pedro");
		assertThat(rows("SELECT user_id::text FROM stock_movement WHERE product_id = " + water + " ORDER BY id"))
			.containsExactly("" + userId, "" + pedroId);
		// In the shipment, both companies still see who it was.
		assertThat(list(browser.get("/api/v1/shipments/" + shipment), "events")).extracting(event -> event.get("user"))
			.containsExactly("Lucía Prueba", "Pedro Prueba");
	}

	// The sender did not accept that 8 arrived: the shipment is on its way again, and all of it goes back.
	@Test
	void givesBackWhatWasSentAndNotWhatWasCounted() {
		var counted = pedro.send("POST", "/api/v1/shipments/" + shipment + "/count",
				"{\"version\":0,\"lines\":[{\"lineId\":%d,\"quantity\":8,\"reason\":\"MISSING\"},{\"lineId\":%d,\"quantity\":0,\"reason\":\"DAMAGED\"}]}"
					.formatted(lineOf(water), lineOf(chips)));
		assertThat(counted.status()).isEqualTo(200);
		jdbc.update("UPDATE shipment SET status = 'IN_TRANSIT', version = 2");
		jdbc.update("INSERT INTO shipment_event (shipment_id, type, user_id, reason) VALUES (?, 'DIFFERENCE_REJECTED', ?, ?)",
				shipment, userId, "Salieron 10");

		assertThat(reject(body(2, REASON)).status()).isEqualTo(200);

		assertStock(RETURNED);
		assertThat(rows("SELECT quantity::text FROM stock_movement WHERE type = 'SHIPMENT_RETURNED' ORDER BY product_id"))
			.containsExactly("10", "5");
		assertThat(rows("SELECT concat_ws('|', received_quantity, difference_reason) FROM shipment_line ORDER BY id"))
			.containsExactlyInAnyOrder("8|MISSING", "0|DAMAGED");
		assertThat(rows("SELECT count(*)::text FROM shipment_count")).containsExactly("2");
	}

	@Test
	void givesItBackToAProductThatLostItsBarcodeAndItsPublication() {
		jdbc.update("UPDATE product SET barcode = NULL, published = false WHERE id = ?", water);

		assertThat(reject(body(0, REASON)).status()).isEqualTo(200);

		assertStock(RETURNED);
	}

	// The stock is of the other company: whoever rejects learns that it was not possible, and not why.
	@Test
	void saysNothingAboutTheStockOfTheSenderWhenItDoesNotFit() {
		jdbc.update("UPDATE product SET stock = 999999991 WHERE id = ?", water);

		var answer = reject(body(0, REASON));

		assertThat(answer.error()).isEqualTo("409 OTHER_COMPANY_LIMIT");
		assertThat(answer.body()).containsEntry("data", null)
			.containsEntry("detail", "No pudimos completar la operación. Hablalo con la otra empresa.")
			.doesNotContainKey("errors");
		assertThat(answer.response().body()).doesNotContainIgnoringCase("stock").doesNotContain("1.000.000.000");
		assertStock("WATER|999999991,CHIPS|45,CHICA|4");
		assertThat(returned()).isZero();
		assertThat(rows("SELECT concat_ws('|', status, version) FROM shipment")).containsExactly("IN_TRANSIT|0");
		assertThat(rows("SELECT type FROM shipment_event")).containsExactly("DISPATCHED");
	}

	// The database does not let this happen, so the test turns off its checks for a moment. Without the control,
	// the shipment would end and those units would be lost without an error.
	@Test
	void failsInsteadOfLosingUnitsWhenAProductIsNotThere(CapturedOutput output,
			@Autowired TransactionTemplate transaction) {
		transaction.executeWithoutResult(status -> {
			jdbc.execute("SET LOCAL session_replication_role = replica");
			jdbc.update("UPDATE shipment_line SET origin_product_id = 999999 WHERE id = ?", lineOf(chips));
		});

		assertThat(reject(body(0, REASON)).error()).isEqualTo("500 UNEXPECTED_ERROR");

		assertThat(output).contains("A product of shipment " + shipment + " is missing");
		assertNothingChanged();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			reason  | {"version":0}
			reason  | {"version":0,"reason":null}
			reason  | {"version":0,"reason":""}
			reason  | {"version":0,"reason":"   "}
			reason  | {"version":0,"reason":"dos\\nrenglones"}
			reason  | {"version":0,"reason":"nulo\\u0000"}
			version | {"reason":"No lo pedimos"}
			""")
	void namesTheWrongField(String field, String json) {
		assertRejected(reject(json), field);
		assertNothingChanged();
	}

	@Test
	void takesAReasonOfUpToFiveHundredCharactersWithoutTheSpacesAround() {
		assertRejected(reject(body(0, "a".repeat(501))), "reason");
		assertNothingChanged();

		assertThat(reject(body(0, "  " + "a".repeat(500) + "  ")).status()).isEqualTo(200);

		assertThat(rows("SELECT reason FROM shipment_event WHERE type = 'REJECTED'")).containsExactly("a".repeat(500));
	}

	@Test
	void letsOnlyTheReceiverReject() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var marta = signedIn("marta@prueba.example");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		String json = body(0, REASON);

		assertThat(reject(browser, shipment, json).error()).isEqualTo("403 NOT_ALLOWED");
		for (Long number : List.of(shipment, 999_999L)) {
			assertThat(reject(marta, number, json).error()).isEqualTo("404 NOT_FOUND");
		}
		assertThat(reject(signedIn("platform@prueba.example"), shipment, json).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(reject(visitor, shipment, json).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(pedro.sendWithoutCsrf("POST", "/api/v1/shipments/" + shipment + "/reject", json).error())
			.isEqualTo("403 INVALID_CSRF");
		assertNothingChanged();
	}

	@Test
	void saysThatTheOtherCompanyIsSuspendedOnlyToTheReceiver() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		var marta = signedIn("marta@prueba.example");
		suspend(companyId);

		assertThat(reject(body(7, REASON)).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		assertThat(reject(marta, shipment, body(0, REASON)).error()).isEqualTo("404 NOT_FOUND");

		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL");
		suspend(kiosk);
		assertThat(reject(browser, shipment, body(0, REASON)).error()).isEqualTo("403 NOT_ALLOWED");
		assertNothingChanged();
	}

	@Test
	void refusesAnOldVersionBeforeLookingAtTheStatus() {
		assertThat(reject(body(0, REASON)).status()).isEqualTo(200);
		String before = stored();

		assertThat(reject(body(0, REASON)).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(reject(body(1, REASON)).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(stored()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "WITH_DIFFERENCES", "RECEIVED", "REJECTED", "CANCELLED" })
	void rejectsOnlyWhatIsOnItsWay(String status) {
		jdbc.update("UPDATE shipment SET status = ?", status);
		String before = stored();

		assertThat(reject(body(0, REASON)).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(stored()).isEqualTo(before);
	}

	// The probe is a sequence because a rollback does not undo it: it keeps what the transaction saw.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			INSERT ON stock_movement | NEW.quantity = 5 | SELECT count(*) FROM stock_movement WHERE type = 'SHIPMENT_RETURNED' | 1
			INSERT ON shipment_event | true             | SELECT sum(stock) FROM product WHERE code IN ('WATER', 'CHIPS')     | 150
			UPDATE ON shipment       | true             | SELECT count(*) FROM shipment_event WHERE type = 'REJECTED'         | 1
			""")
	void givesNothingBackWhenAStepFails(String when, String condition, String seen, int expected) {
		jdbc.execute("CREATE SEQUENCE test_probe");
		jdbc.execute("""
				CREATE FUNCTION test_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
				IF %s THEN PERFORM setval('test_probe', (%s)); RAISE EXCEPTION 'test failure'; END IF;
				RETURN NEW; END $$""".formatted(condition, seen));
		jdbc.execute("CREATE TRIGGER test_failure BEFORE " + when + " FOR EACH ROW EXECUTE FUNCTION test_failure()");

		assertThat(reject(body(0, REASON)).error()).isEqualTo("500 UNEXPECTED_ERROR");

		assertThat(rows("SELECT last_value::text FROM test_probe")).containsExactly("" + expected);
		assertNothingChanged();
		jdbc.execute("DROP FUNCTION test_failure() CASCADE");
		assertThat(reject(body(0, REASON)).status()).isEqualTo(200);
		assertStock(RETURNED);
	}

	@Test
	void doesOneThingWhenSomeoneCountsAndSomeoneRejectsAtOnce() {
		insertUser(kiosk, "ana@prueba.example", "OPERATOR");
		var ana = signedIn("ana@prueba.example");
		String everything = "{\"version\":0,\"lines\":[{\"lineId\":%d,\"quantity\":10},{\"lineId\":%d,\"quantity\":5}]}"
			.formatted(lineOf(water), lineOf(chips));

		var answers = overlapping("SELECT id FROM shipment FOR UPDATE",
				() -> ana.send("POST", "/api/v1/shipments/" + shipment + "/count", everything),
				() -> reject(body(0, REASON)));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(200, 409);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
		boolean counted = answers.getFirst().status() == 200;
		assertStock(counted ? "WATER|90,CHIPS|45,CHICA|14,AUTO-0001|5" : RETURNED);
		assertThat(returned()).isEqualTo(counted ? 0 : 2);
		assertThat(rows("SELECT concat_ws('|', status, version) FROM shipment"))
			.containsExactly(counted ? "RECEIVED|1" : "REJECTED|1");
		assertThat(rows("SELECT count(*)::text FROM shipment_event")).containsExactly("2");
	}

	@Test
	void givesBackOnceWhenTwoPeopleRejectAtOnce() {
		insertUser(kiosk, "ana@prueba.example", "OPERATOR");
		var ana = signedIn("ana@prueba.example");

		var answers = overlapping("SELECT id FROM shipment FOR UPDATE", () -> reject(body(0, REASON)),
				() -> reject(ana, shipment, body(0, REASON)));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(200, 409);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
		assertStock(RETURNED);
		assertThat(returned()).isEqualTo(2);
		assertThat(rows("SELECT count(*)::text FROM shipment_event WHERE type = 'REJECTED'")).containsExactly("1");
	}

	// Both wait for the water, and neither loses the change of the other.
	@Test
	void givesBackWhileTheSenderSellsTheSameProduct() {
		var answers = overlapping("SELECT id FROM product WHERE id = " + water + " FOR UPDATE",
				() -> reject(body(0, REASON)),
				() -> browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
						"/api/v1/products/" + water + "/movements", "{\"type\":\"OUTBOUND\",\"quantity\":30}"));

		assertThat(answers).extracting(Answer::status).containsExactly(200, 201);
		assertStock("WATER|70,CHIPS|50,CHICA|4");
	}

	// The water has the lowest id, but it is after the chips on disk, because of the last update.
	@Test
	void locksTheProductsByIdWhateverTheirPlace(@Autowired TransactionTemplate transaction) {
		jdbc.update("UPDATE product SET price = 1 WHERE id = ?", water);

		var answer = transaction.execute(status -> {
			jdbc.queryForList("SELECT id FROM product WHERE id = ? FOR UPDATE", water);
			var running = CompletableFuture.supplyAsync(() -> reject(body(0, REASON)));
			waitUntilBlocked(1);
			assertThat(rows("SELECT code FROM product WHERE id = " + chips + " FOR UPDATE SKIP LOCKED"))
				.containsExactly("CHIPS");
			return running;
		}).join();

		assertThat(answer.status()).isEqualTo(200);
		assertStock(RETURNED);
	}

	@Test
	void searchesTheSameForTwoAndForFiftyLines(CapturedOutput output, @Autowired LoggingSystem logging) {
		String[] items = new String[50];
		for (int number = 0; number < 50; number++) {
			items[number] = item(insertProduct(companyId, "P-" + number, "Producto", "77900000" + (1000 + number), 5), 1);
		}
		Long large = dispatch(items);

		logging.setLogLevel("org.hibernate.SQL", LogLevel.DEBUG);
		try {
			int start = output.toString().length();
			assertThat(reject(body(0, REASON)).status()).isEqualTo(200);
			int middle = output.toString().length();
			assertThat(reject(pedro, large, body(0, REASON)).status()).isEqualTo(200);

			long two = searches(output.toString().substring(start, middle));
			assertThat(two).isPositive();
			assertThat(searches(output.toString().substring(middle))).isEqualTo(two);
		}
		finally {
			logging.setLogLevel("org.hibernate.SQL", null);
		}
		assertThat(returned()).isEqualTo(52);
	}

	private long searches(String log) {
		return log.lines().filter(line -> line.contains("org.hibernate.SQL") && line.contains(": select ")
				&& !line.contains("nextval")).count();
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

	private Answer reject(String json) {
		return reject(pedro, shipment, json);
	}

	private Answer reject(Browser person, Long id, String json) {
		return person.send("POST", "/api/v1/shipments/" + id + "/reject", json);
	}

	private String body(int version, String reason) {
		return "{\"version\":" + version + ",\"reason\":\"" + reason + "\"}";
	}

	private Long lineOf(Long product) {
		return jdbc.queryForObject("SELECT id FROM shipment_line WHERE shipment_id = ? AND origin_product_id = ?", Long.class,
				shipment, product);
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
		assertThat(returned()).isZero();
		assertThat(rows("SELECT concat_ws('|', status, version) FROM shipment")).containsExactly("IN_TRANSIT|0");
		assertThat(rows("SELECT type FROM shipment_event")).containsExactly("DISPATCHED");
	}

	/** Code and stock of every product of both companies. */
	private void assertStock(String expected) {
		assertThat(rows("SELECT concat_ws('|', code, stock) FROM product ORDER BY code LIKE 'AUTO-%', id"))
			.containsExactly(expected.split(","));
	}

	private int returned() {
		return jdbc.queryForObject("SELECT count(*) FROM stock_movement WHERE type = 'SHIPMENT_RETURNED'", Integer.class);
	}

	/** Everything that a refused rejection must not change. */
	private String stored() {
		return rows("""
				SELECT concat((SELECT string_agg(s::text, ',' ORDER BY id) FROM shipment s),
				(SELECT string_agg(e::text, ',' ORDER BY id) FROM shipment_event e),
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
