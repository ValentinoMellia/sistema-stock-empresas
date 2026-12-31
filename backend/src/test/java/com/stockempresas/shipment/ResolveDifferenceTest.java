package com.stockempresas.shipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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
 * Lucía sent 10 waters, 5 packs of chips and 6 candies to the kiosk of Pedro. He counted 8 waters, all the chips
 * and no candy, and she has to answer. The kiosk already has 4 units of the same water with another name.
 */
class ResolveDifferenceTest extends AbstractApiTest {

	private static final String WATER = "2000000000015";

	private static final String CHIPS = "2000000000039";

	private static final String CANDY = "2000000000022";

	private static final String REASON = "Salieron 10, contalas de nuevo";

	/** What the two companies have until the difference is accepted. */
	private static final String BEFORE = "WATER|90,CHIPS|45,CANDY|14,CHICA|4";

	/** The 2 waters and the 6 candies are back, and the candy never gets a product in the kiosk. */
	private static final String ACCEPTED = "WATER|92,CHIPS|45,CANDY|20,CHICA|12,AUTO-0001|5";

	private Long kiosk;


	private Browser pedro;

	private Long water;

	private Long chips;

	private Long candy;

	private Long small;

	private Long shipment;

	@BeforeEach
	void countADifference() {
		browser.signIn(EMAIL, PASSWORD);
		kiosk = insertCompany("Kiosco La Esquina", "30999999992");
		insertUser(kiosk, "pedro@prueba.example", "OPERATOR");
		pedro = signedIn("pedro@prueba.example");
		water = insertProduct(companyId, "WATER", "Agua mineral", WATER, 100);
		chips = insertProduct(companyId, "CHIPS", "Papas fritas", CHIPS, 50);
		candy = insertProduct(companyId, "CANDY", "Caramelos", CANDY, 20);
		small = insertProduct(kiosk, "CHICA", "Agua chica", WATER, 4);
		jdbc.update("UPDATE product SET price = 100 WHERE company_id = ?", companyId);
		shipment = dispatch(browser, kiosk, item(water, 10), item(chips, 5), item(candy, 6));
		count(pedro, shipment, 0, 8, 5, 0);
	}

	@AfterEach
	void stopCreatingFailures() {
		jdbc.execute("DROP FUNCTION IF EXISTS test_failure() CASCADE");
		jdbc.execute("DROP SEQUENCE IF EXISTS test_probe");
	}

	// Lucía accepts, but the units enter in the kiosk: also the new product is of the kiosk.
	@Test
	void takesInWhatArrivedAndGivesBackTheRest() {
		var answer = accept();

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(browser.get("/api/v1/shipments/" + shipment).body())
			.containsEntry("status", "RECEIVED")
			.containsEntry("version", 2)
			.containsEntry("total", 1300.0)
			.containsEntry("actions", List.of());
		assertThat(list(browser.get("/api/v1/shipments"), "content")).extracting(row -> row.get("total")).containsExactly(1300.0);
		assertThat(list(answer, "lines")).extracting(line -> join(line.get("sentQuantity"), line.get("receivedQuantity")))
			.containsExactly("10|8", "5|5", "6|0");
		assertThat(list(answer, "events")).extracting(event -> event.get("type"))
			.containsExactly("DISPATCHED", "COUNTED_WITH_DIFFERENCES", "DIFFERENCE_ACCEPTED");

		assertStock(ACCEPTED);
		Long created = jdbc.queryForObject("SELECT id FROM product WHERE code = 'AUTO-0001'", Long.class);
		assertThat(rows("SELECT concat_ws('|', company_id, name, barcode) FROM product WHERE id = " + created))
			.containsExactly(join(kiosk, "Papas fritas", CHIPS));
		assertThat(rows("""
				SELECT concat_ws('|', type, product_id, company_id, quantity, resulting_stock, user_id, shipment_id)
				FROM stock_movement WHERE type IN ('SHIPMENT_RECEIVED', 'SHIPMENT_RETURNED')"""))
			.containsExactlyInAnyOrder(join("SHIPMENT_RECEIVED", small, kiosk, 8, 12, userId, shipment),
					join("SHIPMENT_RECEIVED", created, kiosk, 5, 5, userId, shipment),
					join("SHIPMENT_RETURNED", water, companyId, 2, 92, userId, shipment),
					join("SHIPMENT_RETURNED", candy, companyId, 6, 20, userId, shipment));
		assertThat(rows("SELECT concat_ws('|', sent_quantity, received_quantity, destination_product_id) FROM shipment_line ORDER BY id"))
			.containsExactly(join(10, 8, small), join(5, 5, created), "6|0");
		assertThat(rows("""
				SELECT concat_ws('|', shipment_id, user_id, reason IS NULL, created_at = '%s') FROM shipment_event
				WHERE type = 'DIFFERENCE_ACCEPTED'""".formatted(clock.instant())))
			.containsExactly(join(shipment, userId, "t", "t"));
	}

	// Lucía accepted, so in the kiosk only her company is named; the sale of Pedro still has his name.
	@Test
	void namesOnlyTheCompanyOfWhoAcceptedInTheHistoryOfTheReceiver() {
		jdbc.update("UPDATE app_user SET name = 'Pedro Prueba' WHERE company_id = ?", kiosk);
		assertThat(accept().status()).isEqualTo(200);
		assertThat(pedro.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
				"/api/v1/products/" + small + "/movements", "{\"type\":\"OUTBOUND\",\"quantity\":3}").status()).isEqualTo(201);

		var history = pedro.get("/api/v1/products/" + small + "/movements");

		assertThat(list(history, "content"))
			.extracting(row -> join(row.get("type"), row.get("user"), row.get("otherCompany")))
			.containsExactly("OUTBOUND|Pedro Prueba|null", "SHIPMENT_RECEIVED|null|Distribuidora de prueba");
		assertThat(history.response().body()).doesNotContain("Lucía");
		assertThat(list(browser.get("/api/v1/products/" + water + "/movements"), "content"))
			.extracting(row -> join(row.get("type"), row.get("user"), row.get("otherCompany")))
			.containsExactly("SHIPMENT_RETURNED|Lucía Prueba|null", "SHIPMENT_DISPATCHED|Lucía Prueba|null");
		// In the shipment, both companies still see who it was.
		assertThat(list(pedro.get("/api/v1/shipments/" + shipment), "events")).extracting(event -> event.get("user"))
			.containsExactly("Lucía Prueba", "Pedro Prueba", "Lucía Prueba");
	}

	@Test
	void givesEverythingBackWhenNothingArrived() {
		assertThat(refuse(refusal(1, REASON)).status()).isEqualTo(200);
		count(pedro, shipment, 2, 0, 0, 0);

		var answer = answer(browser, shipment, "accept-difference", "{\"version\":3}");

		assertThat(answer.body()).containsEntry("status", "RECEIVED").containsEntry("total", 0.0);
		assertStock("WATER|100,CHIPS|50,CANDY|20,CHICA|4");
		assertThat(rows("SELECT DISTINCT type FROM stock_movement WHERE company_id = " + kiosk)).isEmpty();
		assertThat(rows("SELECT id::text FROM shipment_line WHERE destination_product_id IS NOT NULL")).isEmpty();
	}

	// What is in the two companies and on the way is always the same.
	@Test
	void neverChangesHowManyUnitsThereAre() {
		String units = "%s|104,%s|20,%s|50".formatted(WATER, CANDY, CHIPS);
		assertUnits(units);
		assertThat(refuse(refusal(1, REASON)).status()).isEqualTo(200);
		assertUnits(units);
		count(pedro, shipment, 2, 9, 0, 6);
		assertUnits(units);
		assertThat(answer(browser, shipment, "accept-difference", "{\"version\":3}").status()).isEqualTo(200);
		assertUnits(units);
	}

	@Test
	void sendsItBackToBeCountedAgainAndKeepsTheFirstCount() {
		var answer = refuse(refusal(1, REASON));

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(browser.get("/api/v1/shipments/" + shipment).body())
			.containsEntry("status", "IN_TRANSIT")
			.containsEntry("version", 2)
			.containsEntry("total", 2100.0)
			.containsEntry("actions", List.of());
		var seen = pedro.get("/api/v1/shipments/" + shipment);
		assertThat(seen.body()).containsEntry("actions", List.of("count", "reject"));
		assertThat(list(seen, "events")).extracting(event -> join(event.get("type"), event.get("reason")))
			.containsExactly("DISPATCHED|null", "COUNTED_WITH_DIFFERENCES|null", "DIFFERENCE_REJECTED|" + REASON);
		assertThat(rows("""
				SELECT concat_ws('|', shipment_id, user_id, reason, created_at = '%s') FROM shipment_event
				WHERE type = 'DIFFERENCE_REJECTED'""".formatted(clock.instant())))
			.containsExactly(join(shipment, userId, REASON, "t"));
		assertStock(BEFORE);
		assertThat(entered()).isZero();

		count(pedro, shipment, 2, 9, 5, 6);

		assertThat(rows("""
				SELECT concat_ws('|', c.event_id = (SELECT min(event_id) FROM shipment_count), quantity,
				coalesce(c.reason, '-')) FROM shipment_count c ORDER BY c.event_id, line_id"""))
			.containsExactly("t|8|MISSING", "t|5|-", "t|0|MISSING", "f|9|MISSING", "f|5|-", "f|6|-");
		assertThat(rows("SELECT received_quantity::text FROM shipment_line ORDER BY id")).containsExactly("9", "5", "6");
		assertStock(BEFORE);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			reason  | {"version":1}
			reason  | {"version":1,"reason":null}
			reason  | {"version":1,"reason":"   "}
			reason  | {"version":1,"reason":"dos\\nrenglones"}
			version | {"reason":"Salieron 10"}
			""")
	void namesTheWrongFieldOfARefusal(String field, String json) {
		String before = stored();

		assertRejected(refuse(json), field);
		assertThat(stored()).isEqualTo(before);
	}

	@Test
	void takesAReasonOfUpToFiveHundredCharacters() {
		String before = stored();

		assertRejected(refuse(refusal(1, "a".repeat(501))), "reason");
		assertThat(stored()).isEqualTo(before);
		assertThat(refuse(refusal(1, "a".repeat(500))).status()).isEqualTo(200);
	}

	@Test
	void asksForTheVersionToAccept() {
		String before = stored();

		assertRejected(answer(browser, shipment, "accept-difference", "{}"), "version");
		assertThat(stored()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "accept-difference", "reject-difference" })
	void letsOnlyTheSenderAnswer(String action) {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var marta = signedIn("marta@prueba.example");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		String json = refusal(1, REASON);
		String before = stored();

		assertThat(answer(pedro, shipment, action, json).error()).isEqualTo("403 NOT_ALLOWED");
		for (Long number : List.of(shipment, 999_999L)) {
			assertThat(answer(marta, number, action, json).error()).isEqualTo("404 NOT_FOUND");
		}
		assertThat(answer(signedIn("platform@prueba.example"), shipment, action, json).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(answer(visitor, shipment, action, json).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("POST", "/api/v1/shipments/" + shipment + "/" + action, json).error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(stored()).isEqualTo(before);
	}

	// It goes before the version, and only who can answer gets to know it. A suspended sender has no session.
	@ParameterizedTest
	@ValueSource(strings = { "accept-difference", "reject-difference" })
	void waitsWhileOneOfTheTwoIsSuspended(String action) {
		String before = stored();
		suspend(kiosk);
		assertThat(answer(browser, shipment, action, refusal(7, REASON)).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");

		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL");
		suspend(companyId);
		assertThat(answer(browser, shipment, action, refusal(1, REASON)).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(answer(pedro, shipment, action, refusal(1, REASON)).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(stored()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "accept-difference", "reject-difference" })
	void letsAnOperatorOfACompanyThatStoppedSellingAnswer(String action) {
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", companyId);
		insertUser(companyId, "carla@prueba.example", "OPERATOR");

		assertThat(answer(signedIn("carla@prueba.example"), shipment, action, refusal(1, REASON)).status()).isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(strings = { "accept-difference", "reject-difference" })
	void refusesAnOldVersionBeforeLookingAtTheStatus(String action) {
		String before = stored();
		assertThat(answer(browser, shipment, action, refusal(0, REASON)).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(stored()).isEqualTo(before);

		for (String status : List.of("IN_TRANSIT", "RECEIVED", "REJECTED", "CANCELLED")) {
			jdbc.update("UPDATE shipment SET status = ?", status);
			before = stored();
			assertThat(answer(browser, shipment, action, refusal(0, REASON)).error()).isEqualTo("409 VERSION_CONFLICT");
			assertThat(answer(browser, shipment, action, refusal(1, REASON)).error()).isEqualTo("409 INVALID_STATUS");
			assertThat(stored()).isEqualTo(before);
		}
	}

	@Test
	void saysNothingAboutTheStockOfTheReceiverWhenItDoesNotFit() {
		jdbc.update("UPDATE product SET stock = 999999993 WHERE id = ?", small);
		String before = stored();

		var answer = accept();

		assertThat(answer.error()).isEqualTo("409 OTHER_COMPANY_LIMIT");
		assertThat(answer.body()).containsEntry("data", null).doesNotContainKey("errors");
		assertThat(answer.response().body()).doesNotContainIgnoringCase("stock").doesNotContain("1.000.000.000");
		assertThat(stored()).isEqualTo(before);
	}

	// The probe is a sequence because a rollback does not undo it: it keeps what the transaction saw.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			INSERT ON stock_movement | NEW.quantity = 2 | SELECT count(*) FROM stock_movement WHERE type = 'SHIPMENT_RECEIVED' | 2
			INSERT ON shipment_event | true             | SELECT count(*) FROM stock_movement WHERE type = 'SHIPMENT_RETURNED' | 2
			UPDATE ON shipment       | true             | SELECT count(*) FROM shipment_event WHERE type = 'DIFFERENCE_ACCEPTED' | 1
			""")
	void movesNothingWhenAStepFails(String when, String condition, String seen, int expected) {
		String before = stored();
		jdbc.execute("CREATE SEQUENCE test_probe");
		jdbc.execute("""
				CREATE FUNCTION test_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
				IF %s THEN PERFORM setval('test_probe', (%s)); RAISE EXCEPTION 'test failure'; END IF;
				RETURN NEW; END $$""".formatted(condition, seen));
		jdbc.execute("CREATE TRIGGER test_failure BEFORE " + when + " FOR EACH ROW EXECUTE FUNCTION test_failure()");

		assertThat(accept().error()).isEqualTo("500 UNEXPECTED_ERROR");

		assertThat(rows("SELECT last_value::text FROM test_probe")).containsExactly("" + expected);
		assertThat(stored()).isEqualTo(before);
		jdbc.execute("DROP FUNCTION test_failure() CASCADE");
		assertThat(accept().status()).isEqualTo(200);
		assertStock(ACCEPTED);
	}

	@ParameterizedTest
	@ValueSource(strings = { "accept-difference", "reject-difference" })
	void answersOnceWhenTwoPeopleAnswerAtOnce(String other) {
		insertUser(companyId, "carla@prueba.example", "OPERATOR");
		var carla = signedIn("carla@prueba.example");

		var answers = overlapping("SELECT id FROM shipment FOR UPDATE", this::accept,
				() -> answer(carla, shipment, other, refusal(1, REASON)));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(200, 409);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
		boolean accepted = answers.getFirst().status() == 200 || other.equals("accept-difference");
		assertStock(accepted ? ACCEPTED : BEFORE);
		assertThat(entered()).isEqualTo(accepted ? 4 : 0);
		assertThat(rows("SELECT concat_ws('|', status, version) FROM shipment"))
			.containsExactly(accepted ? "RECEIVED|2" : "IN_TRANSIT|2");
		assertThat(rows("SELECT count(*)::text FROM shipment_event")).containsExactly("3");
	}

	// Each one gives to a product and takes back in the other. With the water taken, both wait for it without
	// having the small one, which has a higher id: locking one company and then the other would leave them stuck.
	// The last update puts the water after the small one on disk, so the order is not there by chance.
	@Test
	void acceptsTwoShipmentsThatCrossBetweenTheSameCompanies(@Autowired TransactionTemplate transaction) {
		Long crossed = dispatch(pedro, companyId, item(small, 3));
		count(browser, crossed, 0, 1);
		jdbc.update("UPDATE product SET price = 200 WHERE id = ?", water);

		var running = transaction.execute(status -> {
			jdbc.queryForList("SELECT id FROM product WHERE id = ? FOR UPDATE", water);
			var accepting = List.of(CompletableFuture.supplyAsync(this::accept),
					CompletableFuture.supplyAsync(() -> answer(pedro, crossed, "accept-difference", "{\"version\":1}")));
			waitUntilBlocked(2);
			assertThat(rows("SELECT code FROM product WHERE id = " + small + " FOR UPDATE SKIP LOCKED")).containsExactly("CHICA");
			return accepting;
		});

		assertThat(running).extracting(CompletableFuture::join).extracting(Answer::status).containsExactly(200, 200);
		assertStock("WATER|93,CHIPS|45,CANDY|20,CHICA|11,AUTO-0001|5");
		assertThat(rows("SELECT DISTINCT status FROM shipment")).containsExactly("RECEIVED");
	}

	@Test
	void acceptsWhileTheReceiverSellsTheSameProduct() {
		var answers = overlapping("SELECT id FROM product WHERE id = " + small + " FOR UPDATE", this::accept,
				() -> pedro.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
						"/api/v1/products/" + small + "/movements", "{\"type\":\"OUTBOUND\",\"quantity\":3}"));

		assertThat(answers).extracting(Answer::status).containsExactly(200, 201);
		assertStock(ACCEPTED.replace("CHICA|12", "CHICA|9"));
	}

	// The lock lets both search, and holds both when they create. The one that loses starts again and finds it.
	@Test
	void createsOneProductWhenTwoShipmentsBringItAtOnce() {
		Long another = dispatch(browser, kiosk, item(chips, 7));
		count(pedro, another, 0, 6);

		var answers = overlapping("LOCK TABLE product IN SHARE MODE", this::accept,
				() -> answer(browser, another, "accept-difference", "{\"version\":1}"));

		assertThat(answers).extracting(Answer::status).containsExactly(200, 200);
		assertStock("WATER|92,CHIPS|39,CANDY|20,CHICA|12,AUTO-0001|11");
		assertThat(entered()).isEqualTo(6);
	}

	@Test
	void searchesTheSameForThreeAndForFiftyLines(CapturedOutput output, @Autowired LoggingSystem logging) {
		String[] items = new String[50];
		for (int number = 0; number < 50; number++) {
			items[number] = item(insertProduct(companyId, "P-" + number, "Producto", "77900000" + (1000 + number), 5), 2);
			if (number % 2 == 0) {
				insertProduct(kiosk, "K-" + number, "Propio", "77900000" + (1000 + number), 0);
			}
		}
		Long large = dispatch(browser, kiosk, items);
		count(pedro, large, 0, IntStream.range(0, 50).map(number -> 1).toArray());

		logging.setLogLevel("org.hibernate.SQL", LogLevel.DEBUG);
		try {
			int start = output.toString().length();
			assertThat(accept().status()).isEqualTo(200);
			int middle = output.toString().length();
			assertThat(answer(browser, large, "accept-difference", "{\"version\":1}").status()).isEqualTo(200);

			long three = searches(output.toString().substring(start, middle));
			assertThat(three).isPositive();
			assertThat(searches(output.toString().substring(middle))).isEqualTo(three);
		}
		finally {
			logging.setLogLevel("org.hibernate.SQL", null);
		}
		assertThat(entered()).isEqualTo(104);
	}

	private long searches(String log) {
		return log.lines().filter(line -> line.contains("org.hibernate.SQL") && line.contains(": select ")
				&& !line.contains("nextval")).count();
	}

	private Answer accept() {
		return answer(browser, shipment, "accept-difference", "{\"version\":1}");
	}

	private Answer refuse(String json) {
		return answer(browser, shipment, "reject-difference", json);
	}

	/** Accepting ignores the reason, so the body of a refusal does for both. */
	private Answer answer(Browser person, Long id, String action, String json) {
		return person.send("POST", "/api/v1/shipments/" + id + "/" + action, json);
	}

	private String refusal(int version, String reason) {
		return "{\"version\":" + version + ",\"reason\":\"" + reason + "\"}";
	}

	private Long dispatch(Browser person, Long destination, String... items) {
		var answer = person.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", "/api/v1/shipments",
				"{\"destinationId\":" + destination + ",\"lines\":[" + String.join(",", items) + "]}");
		assertThat(answer.status()).isEqualTo(201);
		return ((Number) answer.body().get("id")).longValue();
	}

	private String item(Long product, int quantity) {
		return "{\"productId\":" + product + ",\"quantity\":" + quantity + "}";
	}

	/** Counts the lines in their order. The reason goes only where something is missing. */
	private void count(Browser person, Long id, int version, int... quantities) {
		var sent = jdbc.queryForList("SELECT id, sent_quantity FROM shipment_line WHERE shipment_id = ? ORDER BY id", id);
		String[] counted = new String[quantities.length];
		for (int index = 0; index < quantities.length; index++) {
			counted[index] = "{\"lineId\":%s,\"quantity\":%d%s}".formatted(sent.get(index).get("id"), quantities[index],
					quantities[index] < (int) sent.get(index).get("sent_quantity") ? ",\"reason\":\"MISSING\"" : "");
		}
		assertThat(person.send("POST", "/api/v1/shipments/" + id + "/count",
				"{\"version\":" + version + ",\"lines\":[" + String.join(",", counted) + "]}").status()).isEqualTo(200);
	}

	private Long insertProduct(Long company, String code, String name, String barcode, int stock) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock) VALUES (?, ?, ?, ?, ?) RETURNING id
				""", Long.class, company, code, name, barcode, stock);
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

	/** Code and stock of every product of both companies. The ones created while testing go last. */
	private void assertStock(String expected) {
		assertThat(rows("SELECT concat_ws('|', code, stock) FROM product ORDER BY code LIKE 'AUTO-%', id"))
			.containsExactly(expected.split(","));
	}

	/** The units of each barcode in the stock of both companies and on the way. */
	private void assertUnits(String expected) {
		assertThat(rows("""
				SELECT concat_ws('|', barcode, sum(units)) FROM (SELECT barcode, stock AS units FROM product
				UNION ALL SELECT barcode, sent_quantity FROM shipment_line l JOIN shipment s ON s.id = l.shipment_id
				WHERE s.status IN ('IN_TRANSIT', 'WITH_DIFFERENCES')) everything GROUP BY barcode ORDER BY barcode"""))
			.containsExactly(expected.split(","));
	}

	private void suspend(Long company) {
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", company);
	}

	/** How many times something entered or came back. */
	private int entered() {
		return jdbc.queryForObject("SELECT count(*) FROM stock_movement WHERE type IN ('SHIPMENT_RECEIVED', 'SHIPMENT_RETURNED')",
				Integer.class);
	}

	/** Everything that a refused operation must not change. */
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
