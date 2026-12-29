package com.stockempresas.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Stream;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Each test starts with an operator, and one product that costs 1500, is not published and is in version 4. */
class PriceAndPublicationTest extends AbstractApiTest {

	private static final String UNCHANGED = "G-225|30|1500.00|f|4";

	private Long productId;

	@BeforeEach
	void signInWithAProduct() {
		jdbc.update("UPDATE app_user SET role = 'OPERATOR', name = 'Carla Prueba' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
		productId = insertProduct(companyId, "G-225");
	}

	@ParameterizedTest
	@CsvSource({ "1650, 1650.00", "1650.5, 1650.50", "1.65e3, 1650.00", "0.01, 0.01", "9999999999.99, 9999999999.99" })
	void changesThePriceAndKeepsBothPrices(String sent, String price) {
		var answer = changePrice(sent, 4);

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.response().body()).contains("\"price\":" + price + ",");
		assertThat(answer.body()).containsEntry("id", productId.intValue()).containsEntry("version", 5);
		assertThat(products()).containsExactly("G-225|30|" + price + "|f|5");
		assertThat(notices()).containsExactly(notice("PRICE", "1500.00", price, false));
		assertThat(jdbc.queryForObject("SELECT created_at FROM catalog_change", Timestamp.class).toInstant())
			.isEqualTo(clock.instant());
	}

	@Test
	void showsTheNoticeOfAPublishedProduct() {
		jdbc.update("UPDATE product SET published = true");

		assertThat(changePrice("1650", 4).status()).isEqualTo(200);

		assertThat(notices()).containsExactly(notice("PRICE", "1500.00", "1650.00", true));
	}

	@Test
	void setsTheFirstPrice() {
		jdbc.update("UPDATE product SET price = NULL");

		assertThat(changePrice("1650", 4).status()).isEqualTo(200);

		assertThat(notices()).containsExactly(notice("PRICE", "", "1650.00", false));
	}

	@Test
	void keepsTheNameThatTheProductHadInAnOldNotice() {
		changePrice("1650", 4);

		assertThat(browser.send("PUT", path(productId), "{\"code\":\"G-225\",\"name\":\"Cola\",\"barcode\":\"96385074\",\"version\":5}").status())
			.isEqualTo(200);

		assertThat(notices()).containsExactly(notice("PRICE", "1500.00", "1650.00", false));
	}

	@ParameterizedTest
	@ValueSource(strings = { "1500", "1500.00", "1.5e3" })
	void doesNothingWithTheSamePrice(String same) {
		var answer = changePrice(same, 4);

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).containsEntry("version", 4);
		assertNothingChanged();

		assertThat(changePrice(same, 3).error()).isEqualTo("409 VERSION_CONFLICT");
		assertNothingChanged();
	}

	@Test
	void refusesAPriceThatStartedFromAnOldVersion() {
		assertThat(changePrice("1650", 3).error()).isEqualTo("409 VERSION_CONFLICT");

		assertNothingChanged();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			price   | {"version":4}
			price   | {"price":null,"version":4}
			price   | {"price":0,"version":4}
			price   | {"price":-1,"version":4}
			price   | {"price":0.001,"version":4}
			price   | {"price":1650.555,"version":4}
			price   | {"price":1650.500,"version":4}
			price   | {"price":10000000000,"version":4}
			price   | {"price":1e999999999,"version":4}
			price   | {"price":1e2147483647,"version":4}
			price   | {"price":1e-999999999,"version":4}
			price   | {"price":"caro","version":4}
			version | {"price":1650}
			version | {"price":1650,"version":null}
			""")
	void namesTheWrongFieldOfAPrice(String field, String json) {
		assertRejected(browser.send("PUT", path(productId) + "/price", json), field);
		assertNothingChanged();
	}

	@Test
	void keepsTheProductAsItWasWhenTheNoticeFails() {
		withoutNotices(() -> {
			assertThat(changePrice("1650", 4).error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertThat(publish(true, 4).error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertNothingChanged();
		});
	}

	@Test
	void letsOnlyOneOfTwoSimultaneousPricesIn() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> changePrice("1650", 4),
				() -> changePrice("1700", 4));

		assertThat(answers).filteredOn(answer -> answer.status() != 200).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
		String price = answers.getFirst().status() == 200 ? "1650.00" : "1700.00";
		assertThat(products()).containsExactly("G-225|30|" + price + "|f|5");
		assertThat(notices()).containsExactly(notice("PRICE", "1500.00", price, false));
	}

	// Whoever goes first, both enter: a sale does not change the version, and its stock is not lost.
	@Test
	void keepsASaleMadeAtTheSameTime() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> changePrice("1650", 4),
				() -> browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
						path(productId) + "/movements", "{\"type\":\"OUTBOUND\",\"quantity\":6}"));

		assertThat(answers).extracting(Answer::status).containsExactly(200, 201);
		assertThat(products()).containsExactly("G-225|24|1650.00|f|5");
	}

	@Test
	void ignoresTheDataThatAPriceCannotChange() {
		Long another = insertCompany("Otra empresa", "30999999991");

		assertThat(browser.send("PUT", path(productId) + "/price", "{\"price\":1650,\"version\":4,\"stock\":99,\"companyId\":"
				+ another + ",\"published\":true}").status()).isEqualTo(200);

		assertThat(products()).containsExactly("G-225|30|1650.00|f|5");
		assertThat(notices()).containsExactly(notice("PRICE", "1500.00", "1650.00", false));
	}

	@Test
	void publishesAndStopsOffering() {
		var published = publish(true, 4);

		assertThat(published.status()).isEqualTo(200);
		assertThat(published.body()).containsEntry("published", true).containsEntry("version", 5);
		assertThat(products()).containsExactly("G-225|30|1500.00|t|5");

		var withdrawn = publish(false, 5);

		assertThat(withdrawn.status()).isEqualTo(200);
		assertThat(withdrawn.body()).containsEntry("published", false).containsEntry("version", 6);
		assertThat(products()).containsExactly("G-225|30|1500.00|f|6");
		assertThat(notices()).containsExactly(notice("PUBLISHED", "", "1500.00", true), notice("WITHDRAWN", "", "", true));
	}

	@Test
	void doesNotPublishWithoutAPrice() {
		jdbc.update("UPDATE product SET price = NULL");

		var answer = publish(true, 4);

		assertThat(answer.error()).isEqualTo("409 PRICE_REQUIRED");
		assertThat(answer.body()).containsEntry("detail", "Poné un precio antes de publicarlo.");
		assertThat(publish(true, 3).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(products()).containsExactly("G-225|30|f|4");
		assertThat(notices()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void doesNothingWithTheSamePublication(boolean same) {
		jdbc.update("UPDATE product SET published = ?", same);
		var before = products();

		assertThat(publish(same, 4).body()).containsEntry("published", same).containsEntry("version", 4);
		assertThat(publish(same, 3).error()).isEqualTo("409 VERSION_CONFLICT");

		assertThat(products()).isEqualTo(before);
		assertThat(notices()).isEmpty();
	}

	// The session stays open: the company stops selling between two requests.
	@Test
	void letsACompanyThatDoesNotSellOnlyStopOffering() {
		assertThat(publish(true, 4).status()).isEqualTo(200);
		jdbc.update("UPDATE company SET sells_to_companies = false");

		assertThat(publish(false, 5).status()).isEqualTo(200);
		var answer = publish(true, 6);

		assertThat(answer.error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertThat(answer.body()).containsEntry("detail", "Tu empresa no tiene activada la venta a otras.");
		assertThat(browser.send("PUT", path(0L) + "/publication", "{\"published\":true,\"version\":0}").error())
			.isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertThat(products()).containsExactly("G-225|30|1500.00|f|6");
		assertThat(notices()).hasSize(2);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			published | {"version":4}
			published | {"published":null,"version":4}
			published | {"published":"si","version":4}
			version   | {"published":true}
			version   | {"published":true,"version":null}
			""")
	void namesTheWrongFieldOfAPublication(String field, String json) {
		assertRejected(browser.send("PUT", path(productId) + "/publication", json), field);
		assertNothingChanged();
	}

	@Test
	void letsOnlyOneInWhenThePriceAndThePublicationChangeAtOnce() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> changePrice("1650", 4), () -> publish(true, 4));

		assertThat(answers).filteredOn(answer -> answer.status() != 200).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
		boolean priceFirst = answers.getFirst().status() == 200;
		assertThat(products()).containsExactly(priceFirst ? "G-225|30|1650.00|f|5" : "G-225|30|1500.00|t|5");
		assertThat(notices()).containsExactly(priceFirst ? notice("PRICE", "1500.00", "1650.00", false)
				: notice("PUBLISHED", "", "1500.00", true));
	}

	@Test
	void answersBusyWhenTheProductIsNotReleased(@Autowired TransactionTemplate transaction) {
		transaction.executeWithoutResult(status -> {
			jdbc.execute("SELECT id FROM product FOR UPDATE");
			var answers = Stream.<Supplier<Answer>>of(() -> changePrice("1650", 4), () -> publish(true, 4))
				.map(CompletableFuture::supplyAsync).toList();
			assertThat(answers).allSatisfy(answer -> assertThat(answer).succeedsWithin(Duration.ofSeconds(15))
				.extracting(Answer::error).isEqualTo("503 BUSY"));
		});
		assertNothingChanged();
	}

	// Carla sets the prices and Martín publishes in the middle. The names are the ones of today.
	@Test
	void showsThePriceChangesFromTheNewestToTheOldest() {
		Long martin = insertUser(companyId, "martin@prueba.example", "SUPERVISOR");
		jdbc.update("UPDATE app_user SET name = 'Martín Prueba' WHERE id = ?", martin);
		jdbc.update("UPDATE product SET price = NULL");
		changePrice("1500", 4);
		String first = clock.instant().toString();
		publish(true, 5);
		clock.advance(Duration.ofMinutes(5));
		signedIn("martin@prueba.example").send("PUT", path(productId) + "/price", "{\"price\":1650,\"version\":6}");
		publish(false, 7);

		var answer = history("");

		assertThat(answer.response().body()).contains("\"oldPrice\":1500.00,\"newPrice\":1650.00");
		assertThat(answer.body()).containsOnlyKeys("content", "page")
			.containsEntry("page", Map.of("size", 20, "number", 0, "totalElements", 2, "totalPages", 1));
		var oldest = new HashMap<String, Object>(Map.of("newPrice", 1500.0, "user", "Carla Prueba", "createdAt", first));
		oldest.put("oldPrice", null);
		assertThat(content(answer)).containsExactly(Map.of("oldPrice", 1500.0, "newPrice", 1650.0, "user", "Martín Prueba",
				"createdAt", clock.instant().toString()), oldest);
		assertThat(notices()).hasSize(4);
	}

	@Test
	void showsOnlyThePricesOfTheProductThatWasAskedFor() {
		Long other = insertProduct(companyId, "OTHER");
		assertThat(changePrice("1650", 4).status()).isEqualTo(200);
		assertThat(browser.send("PUT", path(other) + "/price", "{\"price\":1700,\"version\":4}").status()).isEqualTo(200);

		var answer = history("");

		assertThat(content(answer)).extracting(row -> row.get("newPrice")).containsExactly(1650.0);
		assertThat(answer.body()).containsEntry("page", Map.of("size", 20, "number", 0, "totalElements", 1, "totalPages", 1));
		assertThat(notices()).hasSize(2);
	}

	// The ids are inserted backwards, so the order of the rows on disk is not the order of the ids.
	@Test
	void showsEveryPriceOnceAcrossThePages() {
		for (int id = 1005; id > 1000; id--) {
			insertPriceChange(id, userId);
		}

		var seen = new ArrayList<Object>();
		for (int page = 0; page < 3; page++) {
			seen.addAll(content(history("?size=2&page=" + page)).stream().map(row -> row.get("newPrice")).toList());
		}

		assertThat(seen).containsExactly(1005.0, 1004.0, 1003.0, 1002.0, 1001.0);
		assertThat(history("?size=2").body())
			.containsEntry("page", Map.of("size", 2, "number", 0, "totalElements", 5, "totalPages", 3));
	}

	// A page of 100 holds every change, so Spring Data does not ask for the total.
	@Test
	void usesTheSameQueriesForOneAndForFiftyPeople(@Autowired EntityManagerFactory entities) {
		var statistics = entities.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		insertPriceChangeOfSomeoneNew(1);
		statistics.clear();
		assertThat(content(history("?size=100"))).hasSize(1);
		long one = statistics.getPrepareStatementCount();
		for (int number = 2; number <= 50; number++) {
			insertPriceChangeOfSomeoneNew(number);
		}

		statistics.clear();
		var rows = content(history("?size=100"));

		assertThat(statistics.getPrepareStatementCount()).isEqualTo(one);
		assertThat(rows).hasSize(50).allSatisfy(
				row -> assertThat(row.get("user")).isEqualTo("Person " + (((Double) row.get("newPrice")).intValue() - 1000)));
	}

	@ParameterizedTest
	@CsvSource({ "sort, 'sort=id,desc'", "size, size=101", "page, page=-1" })
	void namesTheWrongFieldOfTheHistory(String field, String query) {
		assertRejected(history("?" + query), field);
	}

	@Test
	void createsAProductWithItsFirstPrice() {
		var created = create(",\"price\":1650.5,\"initialStock\":12");

		assertThat(created.status()).isEqualTo(201);
		assertThat(created.response().body()).contains("\"price\":1650.50,");
		assertThat(created.body()).containsEntry("published", false).containsEntry("version", 0);
		assertThat(products()).containsExactly(UNCHANGED, "NEW|12|1650.50|f|0");
		assertThat(notices()).containsExactly(String.join("|", "PRICE", "Nueva", "", "1650.50", "f",
				"" + created.body().get("id"), "" + companyId, "" + userId));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", ",\"price\":null" })
	void createsAProductWithoutAPrice(String price) {
		assertThat(create(price).body()).containsEntry("price", null);

		assertThat(products()).containsExactly(UNCHANGED, "NEW|0|f|0");
		assertThat(notices()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "-1", "1650.555", "10000000000", "1e999999999", "\"caro\"" })
	void doesNotCreateAProductWithAWrongPrice(String price) {
		assertRejected(create(",\"price\":" + price), "price");
		assertNothingChanged();
	}

	@Test
	void keepsNoProductWhenTheNoticeOfItsPriceFails() {
		withoutNotices(() -> {
			assertThat(create(",\"price\":1650,\"initialStock\":12").error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertNothingChanged();
			assertThat(jdbc.queryForObject("SELECT count(*) FROM stock_movement", Long.class)).isZero();
		});
	}

	@Test
	void letsOnlyThePeopleOfTheCompanyIn() {
		insertUser(insertCompany("Kiosco de prueba", "30999999992"), "pedro@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");

		assertThat(everyOperation(signedIn("pedro@prueba.example"), productId)).containsOnly("404 NOT_FOUND");
		assertThat(everyOperation(browser, 0L)).containsOnly("404 NOT_FOUND");
		assertThat(everyOperation(visitor, productId)).containsOnly("401 SESSION_REQUIRED");
		assertThat(everyOperation(signedIn("platform@prueba.example"), productId)).containsOnly("403 NOT_ALLOWED");
		assertThat(browser.sendWithoutCsrf("PUT", path(productId) + "/price", "{\"price\":1650,\"version\":4}").error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(browser.sendWithoutCsrf("PUT", path(productId) + "/publication", "{\"published\":true,\"version\":4}")
			.error()).isEqualTo("403 INVALID_CSRF");
		assertNothingChanged();
	}

	private List<String> everyOperation(Browser person, Long product) {
		return List.of(person.send("PUT", path(product) + "/price", "{\"price\":1650,\"version\":4}").error(),
				person.send("PUT", path(product) + "/publication", "{\"published\":true,\"version\":4}").error(),
				person.get(path(product) + "/price-changes").error());
	}

	private Answer changePrice(String price, int version) {
		return browser.send("PUT", path(productId) + "/price", "{\"price\":" + price + ",\"version\":" + version + "}");
	}

	private Answer publish(boolean published, int version) {
		return browser.send("PUT", path(productId) + "/publication",
				"{\"published\":" + published + ",\"version\":" + version + "}");
	}

	private Answer history(String query) {
		return browser.get(path(productId) + "/price-changes" + query);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	private Answer create(String more) {
		return browser.send("POST", "/api/v1/products", "{\"code\":\"NEW\",\"name\":\"Nueva\",\"barcode\":\"96385074\"" + more + "}");
	}

	private String path(Long product) {
		return "/api/v1/products/" + product;
	}

	private Long insertProduct(Long company, String code) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, stock, price, version)
				VALUES (?, ?, 'Gaseosa', 30, 1500, 4) RETURNING id
				""", Long.class, company, code);
	}

	private void insertPriceChangeOfSomeoneNew(int number) {
		Long person = insertUser(companyId, "person" + number + "@prueba.example", "OPERATOR");
		jdbc.update("UPDATE app_user SET name = ? WHERE id = ?", "Person " + number, person);
		insertPriceChange(1000 + number, person);
	}

	/** The new price is the id. */
	private void insertPriceChange(int id, Long person) {
		jdbc.update("""
				INSERT INTO catalog_change (id, company_id, product_id, type, name, new_price, visible, user_id)
				VALUES (?, ?, ?, 'PRICE', 'Gaseosa', ?, false, ?)
				""", id, companyId, productId, id, person);
	}

	private Browser signedIn(String email) {
		var another = new Browser(port);
		assertThat(another.signIn(email, PASSWORD).status()).isEqualTo(200);
		return another;
	}

	/** Every notice fails to be saved while the action runs. */
	private void withoutNotices(Runnable action) {
		jdbc.execute("ALTER TABLE catalog_change ADD CONSTRAINT no_notices CHECK (type = '')");
		try {
			action.run();
		}
		finally {
			jdbc.execute("ALTER TABLE catalog_change DROP CONSTRAINT no_notices");
		}
	}

	private void assertRejected(Answer answer, String field) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat((List<?>) answer.body().get("errors")).isNotEmpty()
			.allSatisfy(error -> assertThat(((Map<?, ?>) error).get("field")).isEqualTo(field));
	}

	private void assertNothingChanged() {
		assertThat(products()).containsExactly(UNCHANGED);
		assertThat(notices()).isEmpty();
	}

	/** Code, stock, price, published and version of every product. */
	private List<String> products() {
		return jdbc.queryForList("SELECT concat_ws('|', code, stock, price, published, version) FROM product ORDER BY code",
				String.class);
	}

	private List<String> notices() {
		return jdbc.queryForList("""
				SELECT concat_ws('|', type, name, coalesce(old_price::text, ''), coalesce(new_price::text, ''), visible,
						product_id, company_id, user_id)
				FROM catalog_change ORDER BY id
				""", String.class);
	}

	private String notice(String type, String oldPrice, String newPrice, boolean visible) {
		return String.join("|", type, "Gaseosa", oldPrice, newPrice, visible ? "t" : "f", "" + productId, "" + companyId,
				"" + userId);
	}

}
