package com.stockempresas.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Each test starts with a supervisor, and one product that has 30 units and is in version 4. */
class StockCorrectionTest extends AbstractApiTest {

	private static final String KEY = "7c1f0b52-6d0e-4d0b-9a55-0c9f5b1c2f11";

	private static final String TWO_BROKEN = correction(28, 30, 4);

	private static final String SELL_SIX = "{\"type\":\"OUTBOUND\",\"quantity\":6}";

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private Long productId;

	@BeforeEach
	void signInWithAProduct() {
		jdbc.update("UPDATE app_user SET role = 'SUPERVISOR', name = 'Martín Prueba' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
		productId = insertProduct(companyId, "G-225");
	}

	@Test
	void doesNotLetAnOperatorCorrect() {
		insertUser(companyId, "carla@prueba.example", "OPERATOR");

		assertThat(correct(signedIn("carla@prueba.example"), productId, KEY, TWO_BROKEN).error()).isEqualTo("403 NOT_ALLOWED");

		assertNothingChanged();
	}

	@ParameterizedTest
	@CsvSource({ "SUPERVISOR, 28, -2", "SUPERVISOR, 35, 5", "ADMIN, 0, -30" })
	void leavesTheStockThatWasCounted(String role, int newStock, int difference) {
		jdbc.update("UPDATE app_user SET role = ? WHERE id = ?", role, userId);

		var answer = correct(KEY, correction(newStock, 30, 4));

		assertThat(answer.status()).isEqualTo(201);
		var expected = new HashMap<String, Object>(Map.of("id", answer.body().get("id"), "type", "CORRECTION", "quantity",
				difference, "resultingStock", newStock, "reason", "Dos botellas rotas", "user", "Martín Prueba", "createdAt",
				clock.instant().toString()));
		expected.put("otherCompany", null);
		assertThat(answer.body()).isEqualTo(expected);
		assertThat(jdbc.queryForList("""
				SELECT concat_ws('|', id, product_id, company_id, type, quantity, resulting_stock, reason, request_key, user_id)
				FROM stock_movement
				""", String.class))
			.containsExactly(String.join("|", "" + answer.body().get("id"), "" + productId, "" + companyId, "CORRECTION",
					"" + difference, "" + newStock, "Dos botellas rotas", KEY, "" + userId));
		assertThat(products()).containsExactly("G-225|" + newStock + "|0|5");
	}

	@Test
	void answersTheCurrentStockWhenSomeoneSoldMeanwhile() {
		sell(newKey());

		var late = correct(KEY, TWO_BROKEN);

		assertStockChanged(late, 24, 4);
		assertThat(products()).containsExactly("G-225|24|0|4");
		assertThat(quantities()).containsExactly(-6);

		assertThat(correct(KEY, correction(22, 24, 4)).body()).containsEntry("quantity", -2).containsEntry("resultingStock", 22);
		assertThat(products()).containsExactly("G-225|22|0|5");
	}

	// The stock and the version changed: only STOCK_CHANGED says the numbers to try again with.
	@Test
	void looksAtTheStockBeforeTheVersion() {
		correct(newKey(), TWO_BROKEN);

		assertStockChanged(correct(KEY, correction(27, 30, 4)), 28, 5);
		assertThat(products()).containsExactly("G-225|28|0|5");
	}

	@Test
	void refusesAnOldVersionWithTheSameStock() {
		assertThat(edit(4).status()).isEqualTo(200);

		assertThat(correct(KEY, TWO_BROKEN).error()).isEqualTo("409 VERSION_CONFLICT");

		assertThat(products()).containsExactly("EDITED|30|0|5");
		assertThat(quantities()).isEmpty();
	}

	@Test
	void looksAtTheVersionBeforeWhatIsReserved() {
		jdbc.update("UPDATE product SET reserved = 10, version = 5");

		assertThat(correct(KEY, correction(9, 30, 4)).error()).isEqualTo("409 VERSION_CONFLICT");

		assertThat(products()).containsExactly("G-225|30|10|5");
		assertThat(quantities()).isEmpty();
	}

	@Test
	void letsOnlyOneOfTwoSimultaneousCorrectionsIn() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> correct(newKey(), TWO_BROKEN),
				() -> correct(newKey(), TWO_BROKEN));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 409);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).first()
			.satisfies(answer -> assertStockChanged(answer, 28, 5));
		assertThat(products()).containsExactly("G-225|28|0|5");
		assertThat(quantities()).containsExactly(-2);
	}

	// Whoever goes first, the sale stays: the correction enters before it, or sees another stock.
	@Test
	void keepsASaleMadeAtTheSameTime() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> correct(KEY, TWO_BROKEN), () -> sell(newKey()));

		assertThat(answers.getLast().status()).isEqualTo(201);
		if (answers.getFirst().status() == 201) {
			assertThat(products()).containsExactly("G-225|22|0|5");
			assertThat(quantities()).containsExactlyInAnyOrder(-2, -6);
		}
		else {
			assertStockChanged(answers.getFirst(), 24, 4);
			assertThat(products()).containsExactly("G-225|24|0|4");
			assertThat(quantities()).containsExactly(-6);
		}
	}

	@Test
	void repeatsTheAnswerForARepeatedKey() {
		var first = correct(KEY, TWO_BROKEN);

		var second = correct(KEY, TWO_BROKEN);

		assertThat(first.status()).isEqualTo(201);
		assertThat(second.status()).isEqualTo(201);
		assertThat(second.body()).isEqualTo(first.body());
		assertOneCorrection();
	}

	@Test
	void correctsOnceWhenTheSameKeyArrivesTwiceAtOnce() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> correct(KEY, TWO_BROKEN),
				() -> correct(KEY, TWO_BROKEN));

		assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
		assertThat(answers.getFirst().body()).isEqualTo(answers.getLast().body());
		assertOneCorrection();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"newStock\":27,\"seenStock\":30,\"reason\":\"Dos botellas rotas\",\"version\":4}",
			"{\"newStock\":28,\"seenStock\":28,\"reason\":\"Dos botellas rotas\",\"version\":4}",
			"{\"newStock\":28,\"seenStock\":30,\"reason\":\"Otro\",\"version\":4}",
			"{\"newStock\":28,\"seenStock\":30,\"reason\":\"Dos botellas rotas\",\"version\":5}" })
	void refusesAKeyThatWasUsedForAnotherCorrection(String another) {
		correct(KEY, TWO_BROKEN);

		assertThat(correct(KEY, another).error()).isEqualTo("422 KEY_REUSED");

		assertOneCorrection();
	}

	@Test
	void refusesTheKeyOfAnotherPersonOrProduct() {
		insertUser(companyId, "ana@prueba.example", "ADMIN");
		correct(KEY, TWO_BROKEN);

		assertThat(correct(signedIn("ana@prueba.example"), productId, KEY, TWO_BROKEN).error()).isEqualTo("422 KEY_REUSED");
		assertOneCorrection();

		Long other = insertProduct(companyId, "OTHER");
		assertThat(correct(browser, other, KEY, TWO_BROKEN).error()).isEqualTo("422 KEY_REUSED");
		assertThat(products()).containsExactly("G-225|28|0|5", "OTHER|30|0|4");
		assertThat(quantities()).containsExactly(-2);
	}

	// Each one locks its own product and finds the key free, so only the unique index can stop the second.
	@Test
	void refusesOneOfTwoProductsThatUseTheSameKeyAtOnce() {
		Long other = insertProduct(companyId, "OTHER");

		var answers = overlapping("LOCK TABLE stock_movement IN SHARE MODE", () -> correct(KEY, TWO_BROKEN),
				() -> correct(browser, other, KEY, TWO_BROKEN));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 422);
		boolean firstCorrected = answers.getFirst().status() == 201;
		assertThat(products()).containsExactly(firstCorrected ? "G-225|28|0|5" : "G-225|30|0|4",
				firstCorrected ? "OTHER|30|0|4" : "OTHER|28|0|5");
		assertThat(quantities()).containsExactly(-2);
	}

	@Test
	void doesNotShareAKeyBetweenASaleAndACorrection() {
		String saleKey = newKey();
		sell(saleKey);

		assertThat(correct(saleKey, correction(22, 24, 4)).error()).isEqualTo("422 KEY_REUSED");
		assertThat(products()).containsExactly("G-225|24|0|4");

		correct(KEY, correction(22, 24, 4));
		assertThat(sell(KEY).error()).isEqualTo("422 KEY_REUSED");
		assertThat(products()).containsExactly("G-225|22|0|5");
		assertThat(quantities()).containsExactly(-6, -2);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			reason    | {"newStock":28,"seenStock":30,"version":4}
			reason    | {"newStock":28,"seenStock":30,"reason":null,"version":4}
			reason    | {"newStock":28,"seenStock":30,"reason":"","version":4}
			reason    | {"newStock":28,"seenStock":30,"reason":"   ","version":4}
			reason    | {"newStock":28,"seenStock":30,"reason":"A\\u0000B","version":4}
			newStock  | {"seenStock":30,"reason":"Rota","version":4}
			newStock  | {"newStock":null,"seenStock":30,"reason":"Rota","version":4}
			newStock  | {"newStock":-1,"seenStock":30,"reason":"Rota","version":4}
			newStock  | {"newStock":28.5,"seenStock":30,"reason":"Rota","version":4}
			newStock  | {"newStock":1000000001,"seenStock":30,"reason":"Rota","version":4}
			newStock  | {"newStock":30,"seenStock":30,"reason":"Rota","version":4}
			seenStock | {"newStock":28,"reason":"Rota","version":4}
			seenStock | {"newStock":28,"seenStock":null,"reason":"Rota","version":4}
			seenStock | {"newStock":28,"seenStock":-1,"reason":"Rota","version":4}
			seenStock | {"newStock":28,"seenStock":30.5,"reason":"Rota","version":4}
			seenStock | {"newStock":28,"seenStock":1000000001,"reason":"Rota","version":4}
			version   | {"newStock":28,"seenStock":30,"reason":"Rota"}
			version   | {"newStock":28,"seenStock":30,"reason":"Rota","version":null}
			""")
	void namesTheWrongField(String field, String json) {
		assertRejected(correct(KEY, json), field);
		assertNothingChanged();
	}

	@Test
	void acceptsTheLongestReasonAndTheLargestStock() {
		String json = "{\"newStock\":1000000000,\"seenStock\":30,\"reason\":\"%s\",\"version\":4}";

		assertRejected(correct(KEY, json.formatted("r".repeat(501))), "reason");
		assertThat(correct(KEY, json.formatted("r".repeat(500))).status()).isEqualTo(201);
		assertThat(correct(newKey(), correction(30, 1_000_000_000, 5)).status()).isEqualTo(201);
	}

	@Test
	void asksForAValidKey() {
		assertRejected(browser.send("POST", path(productId), TWO_BROKEN), "Idempotency-Key");
		assertRejected(correct("abc", TWO_BROKEN), "Idempotency-Key");
		assertNothingChanged();
	}

	@Test
	void doesNotGoUnderWhatIsReserved() {
		jdbc.update("UPDATE product SET reserved = 10");

		var tooLow = correct(KEY, correction(9, 30, 4));
		assertThat(tooLow.error()).isEqualTo("409 BELOW_RESERVED");
		assertThat(tooLow.body()).containsEntry("data", Map.of("reserved", 10));
		assertThat(products()).containsExactly("G-225|30|10|4");
		assertThat(quantities()).isEmpty();

		assertThat(correct(KEY, correction(10, 30, 4)).status()).isEqualTo(201);
		assertThat(products()).containsExactly("G-225|10|10|5");
	}

	@Test
	void makesAnOpenEditionFail() {
		correct(KEY, TWO_BROKEN);

		assertThat(edit(4).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(products()).containsExactly("G-225|28|0|5");

		assertThat(edit(5).body()).containsEntry("stock", 28).containsEntry("version", 6);
	}

	@Test
	void keepsTheStockAndTheVersionWhenTheMovementFails() {
		jdbc.execute("ALTER TABLE stock_movement ADD CONSTRAINT no_movements CHECK (quantity = 0)");
		try {
			assertThat(correct(KEY, TWO_BROKEN).error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertNothingChanged();
		}
		finally {
			jdbc.execute("ALTER TABLE stock_movement DROP CONSTRAINT no_movements");
		}
	}

	@Test
	void letsOnlyThePeopleOfTheCompanyCorrect() {
		Long theirCompany = insertCompany("Kiosco de prueba", "30999999992");
		insertUser(theirCompany, "pedro@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");

		assertThat(correct(signedIn("pedro@prueba.example"), productId, KEY, TWO_BROKEN).error()).isEqualTo("404 NOT_FOUND");
		assertThat(correct(browser, 0L, KEY, TWO_BROKEN).error()).isEqualTo("404 NOT_FOUND");
		assertThat(correct(visitor, productId, KEY, TWO_BROKEN).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(correct(signedIn("platform@prueba.example"), productId, KEY, TWO_BROKEN).error())
			.isEqualTo("403 NOT_ALLOWED");
		assertThat(browser.sendWithoutCsrf("POST", path(productId), TWO_BROKEN).error()).isEqualTo("403 INVALID_CSRF");
		assertNothingChanged();
	}

	// Carla creates and sells, Martín corrects, and Carla looks at what everyone did.
	@Test
	void showsTheHistoryFromTheNewestToTheOldest() {
		jdbc.update("UPDATE app_user SET name = 'Carla Prueba' WHERE id = ?",
				insertUser(companyId, "carla@prueba.example", "OPERATOR"));
		var carla = signedIn("carla@prueba.example");
		var created = carla.send("POST", "/api/v1/products", "{\"code\":\"NEW\",\"name\":\"New\",\"barcode\":\"96385074\",\"initialStock\":36}");
		Long id = ((Number) created.body().get("id")).longValue();
		var sale = carla.sendWithHeader("Idempotency-Key", newKey(), "POST", "/api/v1/products/" + id + "/movements", SELL_SIX);
		var correction = correct(browser, id, KEY, correction(28, 30, 0));

		var answer = history(carla, id, "");

		assertThat(answer.body()).containsOnlyKeys("content", "page")
			.containsEntry("page", Map.of("size", 20, "number", 0, "totalElements", 3, "totalPages", 1));
		var rows = content(answer);
		assertThat(rows).hasSize(3);
		assertThat(rows.subList(0, 2)).containsExactly(correction.body(), sale.body());
		assertThat(rows.getLast()).containsEntry("type", "INITIAL_STOCK").containsEntry("quantity", 36)
			.containsEntry("resultingStock", 36).containsEntry("reason", null).containsEntry("user", "Carla Prueba");
		assertThat(rows).extracting(row -> row.get("user")).containsExactly("Martín Prueba", "Carla Prueba", "Carla Prueba");
	}

	// The ids are inserted backwards, so the order of the rows on disk is not the order of the ids.
	@Test
	void showsEveryMovementOnceAcrossThePages() {
		for (int id = 1005; id > 1000; id--) {
			insertMovement(id, productId, userId);
		}

		var seen = new ArrayList<Object>();
		for (int page = 0; page < 3; page++) {
			seen.addAll(content(history(browser, productId, "?size=2&page=" + page)).stream().map(row -> row.get("id")).toList());
		}

		assertThat(seen).containsExactly(1005, 1004, 1003, 1002, 1001);
		assertThat(history(browser, productId, "?size=2").body())
			.containsEntry("page", Map.of("size", 2, "number", 0, "totalElements", 5, "totalPages", 3));
		assertThat(content(history(browser, productId, "?size=2&page=3"))).isEmpty();
	}

	// A page of 100 holds every movement, so Spring Data does not ask for the total.
	@Test
	void usesTheSameQueriesForOneAndForFiftyPeople() {
		insertMovementOfSomeoneNew(1);
		long one = queriesOfTheHistory(1);
		for (int number = 2; number <= 50; number++) {
			insertMovementOfSomeoneNew(number);
		}

		assertThat(queriesOfTheHistory(50)).isEqualTo(one);

		assertThat(content(history(browser, productId, "?size=100"))).allSatisfy(
				row -> assertThat(row.get("user")).isEqualTo("Person " + ((int) row.get("id") - 1000)));
	}

	@Test
	void usesTheSameQueriesWhenEachMovementIsOfAnotherCompany() {
		insertMovementOfSomeoneNew(1);
		long one = queriesOfTheHistory(1);
		for (int number = 10; number < 30; number++) {
			insertMovementOfSomeoneNew(insertCompany("Company " + number, "309999991" + number), number);
		}

		assertThat(queriesOfTheHistory(21)).isEqualTo(one);

		assertThat(content(history(browser, productId, "?size=20"))).allSatisfy(row -> assertThat(row)
			.containsEntry("user", null)
			.containsEntry("otherCompany", "Company " + ((int) row.get("id") - 1000)));
	}

	@ParameterizedTest
	@CsvSource({ "sort, 'sort=id,desc'", "sort, 'sort=createdAt,asc'", "size, size=0", "size, size=101", "page, page=-1" })
	void namesTheWrongFieldOfTheHistory(String field, String query) {
		assertRejected(history(browser, productId, "?" + query), field);
	}

	@ParameterizedTest
	@ValueSource(strings = { "sort.x=1", "sort%5B0%5D=1", "sort%5Bx%5D=1", "page%5B0%5D=1" })
	void ignoresAPartOfAFieldOfTheHistoryWithoutLoggingAnError(String parameter, CapturedOutput output) {
		insertMovement(1001, productId, userId);

		assertThat(content(history(browser, productId, "?" + parameter))).hasSize(1);

		assertThat(output).doesNotContain(" ERROR ");
	}

	@Test
	void showsTheHistoryOnlyToThePeopleOfTheCompany() {
		Long theirCompany = insertCompany("Kiosco de prueba", "30999999992");
		insertUser(theirCompany, "pedro@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		insertMovement(1001, productId, userId);

		assertThat(content(history(browser, insertProduct(companyId, "OTHER"), ""))).isEmpty();
		assertThat(history(signedIn("pedro@prueba.example"), productId, "").error()).isEqualTo("404 NOT_FOUND");
		assertThat(history(browser, 0L, "").error()).isEqualTo("404 NOT_FOUND");
		assertThat(history(new Browser(port), productId, "").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(history(signedIn("platform@prueba.example"), productId, "").error()).isEqualTo("403 NOT_ALLOWED");
	}

	private Answer history(Browser person, Long product, String query) {
		return person.get("/api/v1/products/" + product + "/movements" + query);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	/** The statements that Hibernate prepares to answer the history, including the ones of the session. */
	private long queriesOfTheHistory(int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(content(history(browser, productId, "?size=100"))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

	private void insertMovementOfSomeoneNew(int number) {
		insertMovementOfSomeoneNew(companyId, number);
	}

	private void insertMovementOfSomeoneNew(Long company, int number) {
		Long person = insertUser(company, "person" + number + "@prueba.example", "OPERATOR");
		jdbc.update("UPDATE app_user SET name = ? WHERE id = ?", "Person " + number, person);
		insertMovement(1000 + number, productId, person);
	}

	private void insertMovement(int id, Long product, Long person) {
		jdbc.update("""
				INSERT INTO stock_movement (id, product_id, company_id, type, quantity, resulting_stock, user_id)
				VALUES (?, ?, ?, 'INITIAL_STOCK', 30, 30, ?)
				""", id, product, companyId, person);
	}

	private static String correction(int newStock, int seenStock, int version) {
		return "{\"newStock\":" + newStock + ",\"seenStock\":" + seenStock + ",\"reason\":\" Dos botellas rotas \",\"version\":"
				+ version + "}";
	}

	private Answer correct(String key, String json) {
		return correct(browser, productId, key, json);
	}

	private Answer correct(Browser person, Long product, String key, String json) {
		return person.sendWithHeader("Idempotency-Key", key, "POST", path(product), json);
	}

	private Answer sell(String key) {
		return browser.sendWithHeader("Idempotency-Key", key, "POST", "/api/v1/products/" + productId + "/movements", SELL_SIX);
	}

	private Answer edit(int version) {
		return browser.send("PUT", "/api/v1/products/" + productId,
				"{\"code\":\"EDITED\",\"name\":\"Edited\",\"barcode\":\"96385074\",\"version\":" + version + "}");
	}

	private String path(Long product) {
		return "/api/v1/products/" + product + "/corrections";
	}

	private String newKey() {
		return UUID.randomUUID().toString();
	}

	private Long insertProduct(Long company, String code) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, stock, version) VALUES (?, ?, 'Gaseosa', 30, 4) RETURNING id
				""", Long.class, company, code);
	}

	private Browser signedIn(String email) {
		var another = new Browser(port);
		assertThat(another.signIn(email, PASSWORD).status()).isEqualTo(200);
		return another;
	}

	private void assertStockChanged(Answer answer, int currentStock, int currentVersion) {
		assertThat(answer.error()).isEqualTo("409 STOCK_CHANGED");
		assertThat(answer.body()).containsEntry("data", Map.of("currentStock", currentStock, "currentVersion", currentVersion));
	}

	private void assertRejected(Answer answer, String field) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat((List<?>) answer.body().get("errors")).extracting(error -> ((Map<?, ?>) error).get("field"))
			.isEqualTo(List.of(field));
	}

	private void assertOneCorrection() {
		assertThat(products()).containsExactly("G-225|28|0|5");
		assertThat(quantities()).containsExactly(-2);
	}

	private void assertNothingChanged() {
		assertThat(products()).containsExactly("G-225|30|0|4");
		assertThat(quantities()).isEmpty();
	}

	/** Code, stock, reserved and version of every product. */
	private List<String> products() {
		return jdbc.queryForList("SELECT concat_ws('|', code, stock, reserved, version) FROM product ORDER BY id", String.class);
	}

	private List<Integer> quantities() {
		return jdbc.queryForList("SELECT quantity FROM stock_movement ORDER BY id", Integer.class);
	}

}
