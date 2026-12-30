package com.stockempresas.shipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Each test starts with a kiosk to send to, and with 100 sodas and 50 packs of chips. */
class DispatchShipmentTest extends AbstractApiTest {

	private static final String KEY = "7c1f0b52-6d0e-4d0b-9a55-0c9f5b1c2f11";

	private static final String FULL_STOCK = "SODA|100|0|0,CHIPS|50|0|0";

	@Autowired
	private DataSource dataSource;

	private Long kiosk;

	private Long soda;

	private Long chips;

	@BeforeEach
	void signInWithTwoProducts() {
		jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
		kiosk = insertCompany("Kiosco La Esquina", "30999999992");
		jdbc.update("UPDATE company SET type = 'RETAILER', sells_to_companies = false WHERE id = ?", kiosk);
		insertUser(kiosk, "pedro@prueba.example", "ADMIN");
		soda = insertProduct(companyId, "SODA", "Gaseosa", "2000000000015", 100, "1500.00");
		chips = insertProduct(companyId, "CHIPS", "Papas fritas", "2000000000039", 50, "700.00");
	}

	@Test
	void sendsTheProductsAndDiscountsTheirStock() {
		var answer = dispatch(KEY, tenAndFive());

		assertThat(answer.status()).isEqualTo(201);
		var body = answer.body();
		var lines = lines(answer);
		assertThat(body).isEqualTo(Map.of("id", body.get("id"), "destination", "Kiosco La Esquina", "status", "IN_TRANSIT",
				"total", 18500.0, "createdAt", clock.instant().toString(), "version", 0, "lines", lines));
		assertThat(lines).containsExactly(
				Map.of("id", lines.getFirst().get("id"), "name", "Gaseosa", "barcode", "2000000000015", "unitPrice", 1500.0,
						"sentQuantity", 10),
				Map.of("id", lines.getLast().get("id"), "name", "Papas fritas", "barcode", "2000000000039", "unitPrice", 700.0,
						"sentQuantity", 5));

		assertThat(rows("""
				SELECT concat_ws('|', id, origin_id, destination_id, status, request_key, length(request_hash), version,
				purchase_id IS NULL) FROM shipment WHERE created_at = '%s'""".formatted(clock.instant())))
			.containsExactly(join(body.get("id"), companyId, kiosk, "IN_TRANSIT", KEY, 64, 0, "t"));
		assertThat(rows("""
				SELECT concat_ws('|', id, shipment_id, origin_id, destination_id, origin_product_id, name, barcode, unit_price,
				sent_quantity, num_nulls(destination_product_id, received_quantity, difference_reason))
				FROM shipment_line ORDER BY origin_product_id"""))
			.containsExactly(
					join(lines.getFirst().get("id"), body.get("id"), companyId, kiosk, soda, "Gaseosa", "2000000000015",
							"1500.00", 10, 3),
					join(lines.getLast().get("id"), body.get("id"), companyId, kiosk, chips, "Papas fritas", "2000000000039",
							"700.00", 5, 3));
		assertThat(rows("""
				SELECT concat_ws('|', shipment_id, type, user_id, reason IS NULL) FROM shipment_event
				WHERE created_at = '%s'""".formatted(clock.instant())))
			.containsExactly(join(body.get("id"), "DISPATCHED", userId, "t"));
		assertThat(rows("""
				SELECT concat_ws('|', product_id, company_id, type, quantity, resulting_stock, user_id, shipment_id,
				num_nulls(reason, request_key, request_hash)) FROM stock_movement
				WHERE created_at = '%s' ORDER BY product_id""".formatted(clock.instant())))
			.containsExactly(join(soda, companyId, "SHIPMENT_DISPATCHED", -10, 90, userId, body.get("id"), 3),
					join(chips, companyId, "SHIPMENT_DISPATCHED", -5, 45, userId, body.get("id"), 3));
		assertProducts("SODA|90|0|0,CHIPS|45|0|0");

		assertThat(browser.get("/api/v1/products/" + soda + "/movements").response().body())
			.contains("\"type\":\"SHIPMENT_DISPATCHED\",\"quantity\":-10,\"resultingStock\":90");
	}

	// The probe is a sequence because a rollback does not undo it: it keeps what the transaction saw.
	@Test
	void leavesNoTraceWhenTheSecondDiscountFails() {
		failing("UPDATE ON product", "NEW.id = " + chips, "SELECT stock FROM product WHERE id = " + soda, 90);
	}

	@Test
	void leavesNoTraceWhenTheSecondMovementFails() {
		failing("INSERT ON stock_movement", "NEW.product_id = " + chips, "SELECT count(*) FROM stock_movement", 1);
	}

	@Test
	void leavesNoTraceWhenTheEventFails() {
		failing("INSERT ON shipment_event", "true",
				"SELECT count(*) FROM shipment_line JOIN product ON product.id = origin_product_id WHERE stock IN (90, 45)", 2);
	}

	@Test
	void namesEveryProductThatIsNotEnough() {
		var one = dispatch(KEY, body(kiosk, line(soda, 10), line(chips, 51)));
		assertThat(one.error()).isEqualTo("409 NOT_ENOUGH_STOCK");
		assertThat(one.body()).containsEntry("data", Map.of("products", List.of(shortage(chips, 51, 50))));

		var both = dispatch(KEY, body(kiosk, line(chips, 51), line(soda, 101)));
		assertThat(both.error()).isEqualTo("409 NOT_ENOUGH_STOCK");
		assertThat(both.body()).containsEntry("data",
				Map.of("products", List.of(shortage(soda, 101, 100), shortage(chips, 51, 50))));
		assertNothingChanged();
	}

	@Test
	void namesTheOnlyProductWithoutABarcodeAndChangesNothing() {
		removeBarcode(chips);
		Long third = insertProduct(companyId, "THIRD", "Tercero", "96385074", 5, null);

		var answer = dispatch(KEY, body(kiosk, line(soda, 10), line(chips, 5), line(third, 1)));

		assertBarcodeRequired(answer, chips);
		assertProducts(FULL_STOCK + ",THIRD|5|0|0");
		assertNoShipment();
	}

	@Test
	void namesEveryProductWithoutABarcodeInOrder() {
		removeBarcode(soda);
		removeBarcode(chips);

		var answer = dispatch(KEY, body(kiosk, line(chips, 5), line(soda, 10)));

		assertBarcodeRequired(answer, soda, chips);
		assertNothingChanged();
	}

	@Test
	void asksForTheBarcodeBeforeLookingAtTheStock() {
		removeBarcode(chips);

		var answer = dispatch(KEY, body(kiosk, line(soda, 101), line(chips, 51)));

		assertBarcodeRequired(answer, chips);
		assertNothingChanged();
	}

	@Test
	void sendsWithTheSameKeyOnceTheBarcodeIsLoaded() {
		removeBarcode(chips);
		assertBarcodeRequired(dispatch(KEY, tenAndFive()), chips);
		jdbc.update("UPDATE product SET barcode = '2000000000039' WHERE id = ?", chips);

		assertThat(dispatch(KEY, tenAndFive()).status()).isEqualTo(201);
		assertOneShipment();
	}

	@Test
	void repeatsTheShipmentWhenTheProductLosesItsBarcode() {
		var first = dispatch(KEY, tenAndFive());
		removeBarcode(chips);

		var second = dispatch(KEY, tenAndFive());

		assertThat(second.status()).isEqualTo(201);
		assertThat(second.body()).isEqualTo(first.body());
		assertOneShipment();
	}

	@Test
	void doesNotSendWhatIsReserved() {
		jdbc.update("UPDATE product SET stock = 10, reserved = 8 WHERE id = ?", soda);

		var tooMany = dispatch(KEY, body(kiosk, line(soda, 3)));
		assertThat(tooMany.error()).isEqualTo("409 NOT_ENOUGH_STOCK");
		assertThat(tooMany.body()).containsEntry("data", Map.of("products", List.of(shortage(soda, 3, 2))));
		assertNoShipment();

		assertThat(dispatch(KEY, body(kiosk, line(soda, 2))).status()).isEqualTo(201);
		assertProducts("SODA|8|8|0,CHIPS|50|0|0");
	}

	@Test
	void createsOneShipmentWhenTheSameKeyArrivesTwiceAtOnce() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> dispatch(KEY, tenAndFive()),
				() -> dispatch(KEY, tenAndFive()));

		assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
		assertThat(answers.getFirst().body()).isEqualTo(answers.getLast().body());
		assertOneShipment();
	}

	@Test
	void refusesADifferentShipmentWithTheSameKeyAtOnce() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> dispatch(KEY, body(kiosk, line(soda, 10))),
				() -> dispatch(KEY, body(kiosk, line(soda, 20))));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 422);
		assertThat(answers).filteredOn(answer -> answer.status() == 422).extracting(Answer::error)
			.containsExactly("422 KEY_REUSED");
		assertProducts((answers.getFirst().status() == 201 ? "SODA|90" : "SODA|80") + "|0|0,CHIPS|50|0|0");
		assertThat(counts()).isEqualTo("1|1|1|1");
	}

	@Test
	void repeatsTheAnswerWhateverHappenedAfter() {
		var first = dispatch(KEY, body(kiosk, line(soda, 100), line(chips, 50)));
		assertThat(first.status()).isEqualTo(201);
		suspend(kiosk);

		var second = dispatch(KEY.toUpperCase(), body(kiosk, line(chips, 50), line(soda, 100)));

		assertThat(second.status()).isEqualTo(201);
		assertThat(second.response().body()).isEqualTo(first.response().body());
		assertProducts("SODA|0|0|0,CHIPS|0|0|0");
		assertThat(counts()).isEqualTo("1|2|1|2");
	}

	// The clock of a server has more digits than the database: the first answer must not have them.
	@Test
	void repeatsTheSameDateWithTheClockOfAServer() {
		Duration digits = Duration.ofNanos(123_456_789);
		clock.advance(digits);
		try {
			var first = dispatch(KEY, tenAndFive());
			assertThat(first.status()).isEqualTo(201);

			assertThat(dispatch(KEY, tenAndFive()).body()).isEqualTo(first.body());
			assertOneShipment();
		}
		finally {
			clock.advance(digits.negated());
		}
	}

	@Test
	void refusesAKeyThatWasUsedForSomethingElse() {
		Long another = visibleCompany("Almacén Don Pepe", "30999999993");
		insertUser(companyId, "martin@prueba.example", "OPERATOR");
		dispatch(KEY, tenAndFive());

		for (String json : List.of(body(kiosk, line(soda, 10), line(chips, 6)), body(kiosk, line(soda, 10)),
				body(another, line(soda, 10), line(chips, 5)))) {
			assertThat(dispatch(KEY, json).error()).isEqualTo("422 KEY_REUSED");
		}
		assertThat(dispatch(signedIn("martin@prueba.example"), KEY, tenAndFive()).error()).isEqualTo("422 KEY_REUSED");
		assertOneShipment();
	}

	// Each company chooses its own keys, so the one of another is neither found nor refused.
	@Test
	void givesEachCompanyItsOwnShipmentWithTheSameKey() {
		Long another = visibleCompany("Mayorista Norte", "30999999993");
		Long juice = insertProduct(another, "JUICE", "Jugo", "96385074", 30, "900.00");
		var norte = signedIn("admin30999999993@prueba.example");

		var ours = dispatch(KEY, tenAndFive());
		var theirs = dispatch(norte, KEY, body(kiosk, line(juice, 4)));

		assertThat(List.of(ours, theirs)).extracting(Answer::status).containsExactly(201, 201);
		assertThat(theirs.body().get("id")).isNotEqualTo(ours.body().get("id"));
		assertThat(lines(theirs)).extracting(line -> line.get("name")).containsExactly("Jugo");
		// And each one gets its own again.
		assertThat(dispatch(KEY, tenAndFive()).body()).isEqualTo(ours.body());
		assertThat(dispatch(norte, KEY, body(kiosk, line(juice, 4))).body()).isEqualTo(theirs.body());
		assertThat(rows("SELECT concat_ws('|', id, origin_id, request_key) FROM shipment ORDER BY id"))
			.containsExactlyInAnyOrder(join(ours.body().get("id"), companyId, KEY), join(theirs.body().get("id"), another, KEY));
		assertProducts("SODA|90|0|0,CHIPS|45|0|0,JUICE|26|0|0");
		assertThat(counts()).isEqualTo("2|3|2|3");
	}

	@Test
	void sendsTwoShipmentsWithTheProductsInOppositeOrder() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE",
				() -> dispatch(newKey(), body(kiosk, line(soda, 10), line(chips, 5))),
				() -> dispatch(newKey(), body(kiosk, line(chips, 5), line(soda, 10))));

		assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
		assertProducts("SODA|80|0|0,CHIPS|40|0|0");
		assertThat(counts()).isEqualTo("2|4|2|4");
	}

	// The update moves the soda after the chips on disk: without the order, the chips would be locked first.
	@Test
	void locksTheProductsByIdWhateverTheirPlace(@Autowired TransactionTemplate transaction) {
		jdbc.update("UPDATE product SET published = true WHERE id = ?", soda);

		var answer = transaction.execute(status -> {
			jdbc.queryForList("SELECT id FROM product WHERE id = ? FOR UPDATE", soda);
			var running = CompletableFuture.supplyAsync(() -> dispatch(KEY, body(kiosk, line(chips, 5), line(soda, 10))));
			waitUntilBlocked(1);
			assertThat(rows("SELECT code FROM product WHERE id = " + chips + " FOR UPDATE SKIP LOCKED")).containsExactly("CHIPS");
			return running;
		}).join();

		assertThat(answer.status()).isEqualTo(201);
	}

	@Test
	void letsOnlyOneOfTwoShipmentsTakeTheLastUnits() {
		String sixty = body(kiosk, line(soda, 60));

		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> dispatch(newKey(), sixty),
				() -> dispatch(newKey(), sixty));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 409);
		assertProducts("SODA|40|0|0,CHIPS|50|0|0");
		assertThat(counts()).isEqualTo("1|1|1|1");
	}

	@Test
	void letsOnlyAShipmentOrASaleTakeTheLastUnits() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> dispatch(newKey(), body(kiosk, line(soda, 60))),
				() -> browser.sendWithHeader("Idempotency-Key", newKey(), "POST", "/api/v1/products/" + soda + "/movements",
						"{\"type\":\"OUTBOUND\",\"quantity\":70}"));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 409);
		boolean sent = answers.getFirst().status() == 201;
		assertProducts((sent ? "SODA|40" : "SODA|30") + "|0|0,CHIPS|50|0|0");
		assertThat(counts()).isEqualTo(sent ? "1|1|1|1" : "0|0|0|1");
	}

	@Test
	void letsOnlyACompanyThatSellsDispatchToAnother() {
		assertRejected(dispatch(KEY, body(companyId, line(soda, 1))), "destinationId");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");

		assertThat(dispatch(signedIn("platform@prueba.example"), KEY, tenAndFive()).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(dispatch(signedIn("pedro@prueba.example"), KEY, tenAndFive()).error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertThat(dispatch(visitor, KEY, tenAndFive()).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("POST", "/api/v1/shipments", tenAndFive()).error()).isEqualTo("403 INVALID_CSRF");
		assertNothingChanged();
	}

	// It goes before the key: not even a shipment already sent is shown again.
	@Test
	void refusesACompanyThatStoppedSellingWithTheSessionOpen() {
		dispatch(KEY, tenAndFive());
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", companyId);

		assertThat(dispatch(newKey(), tenAndFive()).error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertThat(dispatch(KEY, tenAndFive()).error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertOneShipment();
	}

	@Test
	void answersTheSameForEveryDestinationThatIsNotVisible() {
		Long unconfirmed = visibleCompany("Sin confirmar", "30999999993");
		jdbc.update("UPDATE app_user SET email_confirmed_at = NULL WHERE company_id = ?", unconfirmed);
		suspend(kiosk);

		for (Long destination : List.of(999_999L, unconfirmed, kiosk)) {
			var answer = dispatch(KEY, body(destination, line(soda, 1)));
			assertThat(answer.error()).isEqualTo("404 NOT_FOUND");
			assertThat(answer.body()).containsEntry("detail", "No lo encontramos.").containsEntry("data", null);
		}
		assertNothingChanged();
	}

	@Test
	void answersTheSameForAMissingProductAndForOneOfAnotherCompany() {
		Long theirs = insertProduct(kiosk, "THEIRS", "Ajeno", null, 10, null);

		for (Long product : List.of(theirs, 999_999L)) {
			var answer = dispatch(KEY, body(kiosk, line(soda, 101), line(product, 1)));
			assertThat(answer.error()).isEqualTo("404 NOT_FOUND");
			assertThat(answer.body()).containsEntry("detail", "No lo encontramos.").containsEntry("data", null);
		}
		assertNoShipment();
		assertProducts(FULL_STOCK + ",THEIRS|10|0|0");
	}

	// The product of another company goes first: neither its barcode nor the missing one of ours is told.
	@Test
	void answersTheSameForAProductOfAnotherCompanyWhenBarcodesAreMissing() {
		removeBarcode(soda);
		Long theirs = insertProduct(kiosk, "THEIRS", "Ajeno", null, 10, null);

		var answer = dispatch(KEY, body(kiosk, line(soda, 1), line(theirs, 1)));

		assertThat(answer.error()).isEqualTo("404 NOT_FOUND");
		assertThat(answer.body()).containsEntry("detail", "No lo encontramos.").containsEntry("data", null);
		assertNoShipment();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			destinationId      | {"lines":[{"productId":S,"quantity":1}]}
			destinationId      | {"destinationId":null,"lines":[{"productId":S,"quantity":1}]}
			destinationId      | {"destinationId":"abc","lines":[{"productId":S,"quantity":1}]}
			lines              | {"destinationId":K}
			lines              | {"destinationId":K,"lines":null}
			lines              | {"destinationId":K,"lines":[]}
			lines              | {"destinationId":K,"lines":[{"productId":S,"quantity":1},{"productId":S,"quantity":2}]}
			lines[0]           | {"destinationId":K,"lines":[null]}
			lines[0].productId | {"destinationId":K,"lines":[{"quantity":1}]}
			lines[1].quantity  | {"destinationId":K,"lines":[{"productId":S,"quantity":1},{"productId":C}]}
			lines[0].quantity  | {"destinationId":K,"lines":[{"productId":S,"quantity":null}]}
			lines[0].quantity  | {"destinationId":K,"lines":[{"productId":S,"quantity":0}]}
			lines[0].quantity  | {"destinationId":K,"lines":[{"productId":S,"quantity":-1}]}
			lines[0].quantity  | {"destinationId":K,"lines":[{"productId":S,"quantity":1.5}]}
			lines[0].quantity  | {"destinationId":K,"lines":[{"productId":S,"quantity":1000001}]}
			""")
	void namesTheWrongField(String field, String json) {
		String body = json.replace("K", "" + kiosk).replace("S", "" + soda).replace("C", "" + chips);

		assertRejected(dispatch(KEY, body), field);
		assertNothingChanged();
	}

	@Test
	void asksForAValidKey() {
		assertRejected(browser.send("POST", "/api/v1/shipments", tenAndFive()), "Idempotency-Key");
		assertRejected(dispatch("1-1-1-1-1", tenAndFive()), "Idempotency-Key");
		assertNothingChanged();
	}

	@Test
	void takesUpToAHundredLinesAndAMillionUnits() {
		jdbc.update("UPDATE product SET stock = 1000000 WHERE id = ?", soda);
		var products = LongStream.rangeClosed(1, 100)
			.mapToObj(number -> insertProduct(companyId, "P-" + number, "Producto", "77900000" + (1000 + number), 5, null))
			.toList();
		var lines = products.stream().map(product -> line(product, 1)).toList();

		String tooMany = lines.stream().collect(Collectors.joining(",")) + "," + line(soda, 1);
		assertRejected(dispatch(KEY, body(kiosk, tooMany)), "lines");
		assertNoShipment();

		assertThat(dispatch(KEY, body(kiosk, lines.toArray(String[]::new))).status()).isEqualTo(201);
		assertThat(rows("SELECT DISTINCT stock::text FROM product WHERE code LIKE 'P-%'")).containsExactly("4");
		assertThat(counts()).isEqualTo("1|100|1|100");
		assertThat(dispatch(newKey(), body(kiosk, line(soda, 1_000_000))).status()).isEqualTo(201);
	}

	// Checking each one of them would keep a processor busy for seconds, even for who cannot dispatch.
	@Test
	void doesNotLookAtTheLinesWhenThereAreTooMany() {
		String lines = String.join(",", Collections.nCopies(13_000, "null"));

		assertRejected(dispatch(KEY, body(kiosk, lines)), "lines");
		assertNothingChanged();
	}

	@Test
	void ignoresTheDataThatTheScreenCannotDecide() {
		var answer = dispatch(KEY, """
				{"destinationId":%d,"originId":%d,"status":"RECEIVED","total":1,
				"lines":[{"productId":%d,"quantity":10,"unitPrice":1},{"productId":%d,"quantity":5,"name":"Otro"}]}"""
			.formatted(kiosk, kiosk, soda, chips));

		assertThat(answer.body()).containsEntry("status", "IN_TRANSIT").containsEntry("total", 18500.0);
		assertThat(rows("SELECT concat_ws('|', origin_id, status) FROM shipment")).containsExactly(join(companyId, "IN_TRANSIT"));
		assertThat(rows("SELECT concat_ws('|', name, unit_price) FROM shipment_line ORDER BY origin_product_id"))
			.containsExactly("Gaseosa|1500.00", "Papas fritas|700.00");
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void sendsProductsWithoutAPrice(boolean onePriced) {
		jdbc.update("UPDATE product SET price = NULL WHERE id = ? OR ?", soda, !onePriced);

		var answer = dispatch(KEY, tenAndFive());

		assertThat(answer.status()).isEqualTo(201);
		assertThat(answer.body()).containsEntry("total", onePriced ? 3500.0 : null);
		assertThat(lines(answer).getFirst()).containsEntry("unitPrice", null);
		assertThat(rows("SELECT coalesce(unit_price::text, '-') FROM shipment_line ORDER BY origin_product_id"))
			.containsExactly("-", onePriced ? "700.00" : "-");
	}

	@Test
	void keepsTheCopyWhenTheProductChanges() {
		var first = dispatch(KEY, tenAndFive());

		jdbc.update("UPDATE product SET name = 'Otra', barcode = '96385074', price = 1 WHERE id = ?", soda);

		assertThat(dispatch(KEY, tenAndFive()).body()).isEqualTo(first.body());
		assertThat(rows("SELECT concat_ws('|', name, barcode, unit_price) FROM shipment_line WHERE origin_product_id = " + soda))
			.containsExactly("Gaseosa|2000000000015|1500.00");
	}

	// The price changes while the shipment waits for the product, and that is the one it has to copy.
	@Test
	void copiesThePriceThatTheProductHasOnceItIsLocked() {
		var answer = overlapping("UPDATE product SET price = 1600 WHERE id = " + soda, () -> dispatch(KEY, tenAndFive()))
			.getFirst();

		assertThat(answer.status()).isEqualTo(201);
		assertThat(lines(answer).getFirst()).containsEntry("unitPrice", 1600.0);
		assertThat(rows("SELECT unit_price::text FROM shipment_line ORDER BY origin_product_id"))
			.containsExactly("1600.00", "700.00");
	}

	// The same with the barcode: what counts is the one that was saved while the shipment waited.
	@Test
	void asksForTheBarcodeThatIsRemovedWhileItWaitsForTheProduct() {
		var answer = overlapping("UPDATE product SET barcode = NULL WHERE id = " + chips, () -> dispatch(KEY, tenAndFive()))
			.getFirst();

		assertBarcodeRequired(answer, chips);
		assertNothingChanged();
	}

	@Test
	void sendsWithTheBarcodeThatIsLoadedWhileItWaitsForTheProduct() {
		removeBarcode(chips);

		var answer = overlapping("UPDATE product SET barcode = '96385074' WHERE id = " + chips,
				() -> dispatch(KEY, tenAndFive()))
			.getFirst();

		assertThat(answer.status()).isEqualTo(201);
		assertThat(lines(answer).getLast()).containsEntry("barcode", "96385074");
		assertThat(rows("SELECT barcode FROM shipment_line ORDER BY origin_product_id"))
			.containsExactly("2000000000015", "96385074");
		assertOneShipment();
	}

	// The edition was opened before the shipment, with version 0, and is saved after it.
	@Test
	void doesNotMakeAnOpenEditionFail() {
		dispatch(KEY, tenAndFive());

		var edited = browser.send("PUT", "/api/v1/products/" + soda,
				"{\"code\":\"EDITED\",\"name\":\"Edited\",\"barcode\":\"96385074\",\"version\":0}");

		assertThat(edited.status()).isEqualTo(200);
		assertProducts("EDITED|90|0|1,CHIPS|45|0|0");
	}

	// Each wait is shorter than the 3 seconds of a product, but together they go over the limit of the operation.
	@Test
	void answersBusyWhenManyProductsAreReleasedLittleByLittle(CapturedOutput output) throws SQLException {
		Long third = insertProduct(companyId, "THIRD", "Tercero", "96385074", 5, null);
		try (var first = blocking("SELECT 1 FROM product WHERE id = " + soda + " FOR UPDATE");
				var second = blocking("SELECT 1 FROM product WHERE id = " + chips + " FOR UPDATE");
				var last = blocking("SELECT 1 FROM product WHERE id = " + third + " FOR UPDATE")) {
			var running = CompletableFuture
				.supplyAsync(() -> timed(body(kiosk, line(soda, 10), line(chips, 5), line(third, 1))));
			CompletableFuture.delayedExecutor(2, TimeUnit.SECONDS).execute(() -> release(first));
			CompletableFuture.delayedExecutor(4, TimeUnit.SECONDS).execute(() -> release(second));
			assertBusyWithin(running.join(), 4, 6, output);
		}
		assertProducts(FULL_STOCK + ",THIRD|5|0|0");
		assertNoShipment();
		assertThat(dispatch(KEY, tenAndFive()).status()).isEqualTo(201);
	}

	@Test
	void answersBusyWhenAProductIsNotReleased(CapturedOutput output) throws SQLException {
		try (var other = blocking("SELECT 1 FROM product WHERE id = " + chips + " FOR UPDATE")) {
			assertBusyWithin(timed(tenAndFive()), 3, 4.5, output);
		}
		assertNothingChanged();
		assertThat(dispatch(KEY, tenAndFive()).status()).isEqualTo(201);
		assertOneShipment();
	}

	// The other transaction has the chips and asks for the soda, which the shipment has while it waits for the chips.
	// It would take 10 seconds to notice, so PostgreSQL always stops the shipment, which looks after one.
	@Test
	void answersBusyWhenPostgresStopsItForADeadlock(CapturedOutput output, @Autowired TransactionTemplate transaction) {
		var answer = transaction.execute(status -> {
			jdbc.execute("SET LOCAL deadlock_timeout = '10s'");
			jdbc.queryForList("SELECT id FROM product WHERE id = ? FOR UPDATE", chips);
			var running = CompletableFuture.supplyAsync(() -> dispatch(KEY, tenAndFive()));
			waitUntilBlocked(1);
			jdbc.queryForList("SELECT id FROM product WHERE id = ? FOR UPDATE", soda);
			return running;
		}).join();

		assertThat(answer.error()).isEqualTo("503 BUSY");
		assertThat(answer.body()).containsEntry("data", null);
		assertThat(output).contains("Deadlock. traceId=" + answer.body().get("traceId")).doesNotContain("Request failed");
		assertNothingChanged();
		assertThat(dispatch(KEY, tenAndFive()).status()).isEqualTo(201);
		assertOneShipment();
	}

	// The other transaction has the key and does not end. This wait has no limit of its own.
	@Test
	void answersBusyWhenTheKeyIsNotReleased(CapturedOutput output) throws SQLException {
		try (var other = blocking("""
				INSERT INTO shipment (origin_id, destination_id, status, request_key, request_hash)
				VALUES (%d, %d, 'IN_TRANSIT', '%s', repeat('0', 64))""".formatted(companyId, kiosk, KEY))) {
			assertBusyWithin(timed(tenAndFive()), 4, 6, output);
		}
		assertNothingChanged();
		assertThat(dispatch(KEY, tenAndFive()).status()).isEqualTo(201);
		assertOneShipment();
	}

	// The first case stops while the transaction is being confirmed. In the others no statement takes
	// too long, but together they do, and the time runs out between two of them.
	@ParameterizedTest
	@ValueSource(strings = { "shipment_event 20", "shipment 3.5,stock_movement 0.4,product 0.4",
			"shipment 3.5,stock_movement 0.3,shipment_line 0.48" })
	void answersBusyWhenTheDatabaseIsSlow(String delays, CapturedOutput output) {
		jdbc.execute("""
				CREATE FUNCTION test_slow() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
				PERFORM pg_sleep(TG_ARGV[0]::numeric); RETURN NEW; END $$""");
		for (String delay : delays.split(",")) {
			String[] part = delay.split(" ");
			jdbc.execute("CREATE TRIGGER test_slow BEFORE INSERT OR UPDATE ON " + part[0]
					+ " FOR EACH ROW EXECUTE FUNCTION test_slow(" + part[1] + ")");
		}
		try {
			assertBusyWithin(timed(tenAndFive()), 4, 6.5, output);
		}
		finally {
			jdbc.execute("DROP FUNCTION test_slow() CASCADE");
		}
		assertNothingChanged();
		assertThat(dispatch(KEY, tenAndFive()).status()).isEqualTo(201);
	}

	private record Timed(Answer answer, double seconds) {
	}

	private Timed timed(String json) {
		long start = System.nanoTime();
		// Without a limit in the server, some of these waits would never end.
		var answer = CompletableFuture.supplyAsync(() -> dispatch(KEY, json)).orTimeout(12, TimeUnit.SECONDS).join();
		return new Timed(answer, (System.nanoTime() - start) / 1e9);
	}

	private void assertBusyWithin(Timed timed, double from, double to, CapturedOutput output) {
		assertThat(timed.answer().error()).isEqualTo("503 BUSY");
		assertThat(timed.seconds()).isBetween(from, to);
		assertThat(output.toString()).doesNotContain("Request failed").doesNotContainPattern(" ERROR \\d+ ---");
	}

	/** Another transaction that keeps its locks until it is closed. */
	private Connection blocking(String sql) throws SQLException {
		var connection = dataSource.getConnection();
		connection.setAutoCommit(false);
		connection.createStatement().execute(sql);
		return connection;
	}

	private void release(Connection connection) {
		try {
			connection.rollback();
		}
		catch (SQLException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** Makes one step of the transaction fail, and checks what that step could see and what is left. */
	private void failing(String when, String condition, String seen, int expected) {
		jdbc.execute("CREATE SEQUENCE test_probe");
		jdbc.execute("""
				CREATE FUNCTION test_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
				IF %s THEN PERFORM setval('test_probe', (%s)); RAISE EXCEPTION 'test failure'; END IF;
				RETURN NEW; END $$""".formatted(condition, seen));
		jdbc.execute("CREATE TRIGGER test_failure BEFORE " + when + " FOR EACH ROW EXECUTE FUNCTION test_failure()");
		try {
			assertThat(dispatch(KEY, tenAndFive()).error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertThat(rows("SELECT last_value::text FROM test_probe")).containsExactly("" + expected);
			assertNothingChanged();
		}
		finally {
			jdbc.execute("DROP FUNCTION test_failure() CASCADE");
			jdbc.execute("DROP SEQUENCE test_probe");
		}
		assertThat(dispatch(KEY, tenAndFive()).status()).isEqualTo(201);
		assertOneShipment();
	}

	private Answer dispatch(String key, String json) {
		return dispatch(browser, key, json);
	}

	private Answer dispatch(Browser person, String key, String json) {
		return person.sendWithHeader("Idempotency-Key", key, "POST", "/api/v1/shipments", json);
	}

	private void removeBarcode(Long product) {
		jdbc.update("UPDATE product SET barcode = NULL WHERE id = ?", product);
	}

	private void assertBarcodeRequired(Answer answer, Long... products) {
		assertThat(answer.error()).isEqualTo("409 BARCODE_REQUIRED");
		assertThat(answer.body()).containsEntry("detail", "Cargale el código de barras antes de mandarlo.")
			.containsEntry("data", Map.of("productIds", Arrays.stream(products).map(Long::intValue).toList()));
	}

	private String tenAndFive() {
		return body(kiosk, line(soda, 10), line(chips, 5));
	}

	private String body(Long destination, String... lines) {
		return "{\"destinationId\":" + destination + ",\"lines\":[" + String.join(",", lines) + "]}";
	}

	private String line(Long product, int quantity) {
		return "{\"productId\":" + product + ",\"quantity\":" + quantity + "}";
	}

	private String newKey() {
		return UUID.randomUUID().toString();
	}

	private Long visibleCompany(String name, String cuit) {
		Long id = insertCompany(name, cuit);
		insertUser(id, "admin" + cuit + "@prueba.example", "ADMIN");
		return id;
	}

	private void suspend(Long company) {
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", company);
	}

	private Long insertProduct(Long company, String code, String name, String barcode, int stock, String price) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock, price) VALUES (?, ?, ?, ?, ?, ?::numeric) RETURNING id
				""", Long.class, company, code, name, barcode, stock, price);
	}

	private Browser signedIn(String email) {
		var another = new Browser(port);
		assertThat(another.signIn(email, PASSWORD).status()).isEqualTo(200);
		return another;
	}

	private Map<String, Object> shortage(Long product, int requested, int available) {
		return Map.of("productId", product.intValue(), "requested", requested, "available", available);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> lines(Answer answer) {
		return (List<Map<String, Object>>) answer.body().get("lines");
	}

	private void assertRejected(Answer answer, String field) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat((List<?>) answer.body().get("errors")).extracting(error -> ((Map<?, ?>) error).get("field"))
			.isEqualTo(List.of(field));
	}

	private void assertOneShipment() {
		assertProducts("SODA|90|0|0,CHIPS|45|0|0");
		assertThat(counts()).isEqualTo("1|2|1|2");
	}

	private void assertNothingChanged() {
		assertProducts(FULL_STOCK);
		assertNoShipment();
	}

	private void assertNoShipment() {
		assertThat(counts()).isEqualTo("0|0|0|0");
	}

	/** Shipments, lines, events and movements. */
	private String counts() {
		return rows("""
				SELECT concat_ws('|', (SELECT count(*) FROM shipment), (SELECT count(*) FROM shipment_line),
				(SELECT count(*) FROM shipment_event), (SELECT count(*) FROM stock_movement))""").getFirst();
	}

	/** Code, stock, reserved and version of every product, separated by commas. */
	private void assertProducts(String expected) {
		assertThat(rows("SELECT concat_ws('|', code, stock, reserved, version) FROM product ORDER BY id"))
			.containsExactly(expected.split(","));
	}

	private List<String> rows(String sql) {
		return jdbc.queryForList(sql, String.class);
	}

	private String join(Object... values) {
		return Arrays.stream(values).map(String::valueOf).collect(Collectors.joining("|"));
	}

}
