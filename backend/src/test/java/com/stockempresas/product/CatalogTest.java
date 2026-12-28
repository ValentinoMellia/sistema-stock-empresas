package com.stockempresas.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Each test starts with an operator of a kiosk, looking at what a supplier offers. */
class CatalogTest extends AbstractApiTest {

	private static final String COMPANIES = "/api/v1/companies/";

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private Long supplierId;

	@BeforeEach
	void signInWithASupplier() {
		jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
		supplierId = insertCompany("Mayorista Centro", "30111111111");
		insertUser(supplierId, "mayorista@prueba.example", "ADMIN");
	}

	@Test
	void showsOnlyThePublishedProductsWithFourFields() {
		Integer soda = offer("G-225", "Gaseosa", "4006381333931", "1650.00");
		Integer bread = offer("P-4", "Pan", null, "900.50");
		insert(supplierId, "X", "Not published", null, "10.00", false);

		var answer = catalog("");

		assertThat(answer.status()).isEqualTo(200);
		var withoutBarcode = new HashMap<String, Object>(Map.of("id", bread, "name", "Pan", "price", 900.5));
		withoutBarcode.put("barcode", null);
		assertThat(content(answer)).containsExactly(
				Map.of("id", soda, "name", "Gaseosa", "barcode", "4006381333931", "price", 1650.0), withoutBarcode);
		assertThat(answer.response().body()).contains("\"price\":1650.00", "\"price\":900.50");
		assertThat(answer.body().get("page"))
			.isEqualTo(Map.of("size", 20, "number", 0, "totalElements", 2, "totalPages", 1));
	}

	@Test
	void answersTheSameForASuspendedAnUnconfirmedAndAMissingCompany() {
		offer("G-225", "Gaseosa", null, "1650.00");
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?",
				supplierId);
		Long unconfirmed = insertCompany("Sin confirmar", "30222222222");
		insertUser(unconfirmed, "nueva@prueba.example", "ADMIN");
		jdbc.update("UPDATE app_user SET email_confirmed_at = NULL WHERE company_id = ?", unconfirmed);
		insert(unconfirmed, "A", "Hidden", null, "10.00", true);

		var missing = browser.get(COMPANIES + "999999/catalog");

		assertThat(missing.error()).isEqualTo("404 NOT_FOUND");
		for (Long id : List.of(supplierId, unconfirmed)) {
			var answer = browser.get(COMPANIES + id + "/catalog");

			assertThat(answer.error()).isEqualTo("404 NOT_FOUND");
			assertThat(answer.body().get("detail")).isEqualTo(missing.body().get("detail"));
		}
	}

	@Test
	void isEmptyWhileTheCompanyDoesNotSell() {
		offer("G-225", "Gaseosa", null, "1650.00");

		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", supplierId);
		var stopped = catalog("");

		assertThat(stopped.status()).isEqualTo(200);
		assertThat(content(stopped)).isEmpty();
		assertThat(jdbc.queryForObject("SELECT published FROM product", Boolean.class)).isTrue();

		jdbc.update("UPDATE company SET sells_to_companies = true WHERE id = ?", supplierId);
		assertThat(names("")).containsExactly("Gaseosa");
	}

	@Test
	void showsTheOwnCatalogAsOthersSeeIt() {
		insert(companyId, "A", "Mine", null, "10.00", true);
		insert(companyId, "B", "Not published", null, "10.00", false);
		offer("G-225", "Gaseosa", null, "1650.00");

		assertThat(content(browser.get(COMPANIES + companyId + "/catalog"))).extracting(product -> product.get("name"))
			.containsExactly("Mine");
		assertThat(names("")).containsExactly("Gaseosa");
	}

	// The internal code is private: searching by it would let anyone guess it.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			''                  | Coca cola, Pan
			?q=                 | Coca cola, Pan
			?q=++OCA++          | Coca cola
			?q=4006381333931    | Coca cola
			?q=400638133393     | ''
			?q=SECRET-1         | ''
			?q=secret           | ''
			""")
	void searchesByNameOrWholeBarcode(String query, String names) {
		offer("SECRET-1", "Coca cola", "4006381333931", "1650.00");
		offer("SECRET-2", "Pan", null, "900.00");
		insert(supplierId, "X", "Coca not published", null, "10.00", false);

		assertThat(String.join(", ", names(query))).isEqualTo(names);
	}

	// In SQL, "%" and "_" stand for any text, and "\" removes that meaning.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			%    | A 100% Juice
			0%   | A 100% Juice
			_    | A a_b
			a_b  | A a_b
			\\    | A c\\d
			c\\d | A c\\d
			""")
	void searchesTheSignsOfSqlAsText(String text, String name) {
		int number = 0;
		for (String each : List.of("A 100% Juice", "A 1000 Juice", "A a_b", "A axb", "A c\\d", "A cd")) {
			offer("P" + number++, each, null, "10.00");
		}

		assertThat(names("?q=" + URLEncoder.encode(text, StandardCharsets.UTF_8))).containsExactly(name);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			''               | Aaaa Bbbb Cccc
			?sort=name,asc   | Aaaa Bbbb Cccc
			?sort=name,desc  | Cccc Bbbb Aaaa
			?sort=price,asc  | Bbbb Cccc Aaaa
			?sort=price,desc | Aaaa Cccc Bbbb
			""")
	void sortsByNameOrPrice(String query, String names) {
		offer("1", "Cccc", null, "20.00");
		offer("2", "Aaaa", null, "30.00");
		offer("3", "Bbbb", null, "10.00");

		assertThat(String.join(" ", names(query))).isEqualTo(names);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			sort | ?sort=stock,asc
			sort | ?sort=code,asc
			q    | ?q=a%00b
			size | ?size=101
			page | ?page=-1
			""")
	void namesTheWrongField(String field, String query) {
		var answer = catalog(query);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asList().singleElement().extracting("field").isEqualTo(field);
	}

	@Test
	void limitsTheSearchedText() {
		assertThat(catalog("?q=" + "a".repeat(161)).error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(catalog("?q=" + "a".repeat(160)).status()).isEqualTo(200);
	}

	// A page of 100 holds every product, so Spring Data does not ask for the total.
	@Test
	void usesTheSameQueriesForOneAndForFiftyProducts() {
		offer("C-1", "Product 1", null, "10.00");
		long one = queries(1);

		for (int number = 2; number <= 50; number++) {
			offer("C-" + number, "Product " + number, null, "10.00");
		}

		assertThat(queries(50)).isEqualTo(one);
	}

	// The ids are inserted backwards, so the order of the rows on disk is not the order of the ids.
	@ParameterizedTest
	@CsvSource({ "name", "price" })
	void showsEveryProductOnceWhenNamesAndPricesRepeat(String field) {
		for (int id = 1045; id > 1000; id--) {
			jdbc.update("""
					INSERT INTO product (id, company_id, code, name, price, published)
					VALUES (?, ?, ?, ?, ?, true)
					""", id, supplierId, "C-" + id, "Name " + id % 3, BigDecimal.valueOf(1 + id % 3));
		}

		assertThat(catalog("?sort=" + field + ",asc").body().get("page"))
			.isEqualTo(Map.of("size", 20, "number", 0, "totalElements", 45, "totalPages", 3));
		var seen = new ArrayList<Object>();
		for (int page = 0; page < 3; page++) {
			seen.addAll(content(catalog("?sort=" + field + ",asc&page=" + page)).stream()
				.map(product -> product.get("id"))
				.toList());
		}

		assertThat(seen).isEqualTo(
				jdbc.queryForList("SELECT id::int FROM product ORDER BY " + field + ", id", Integer.class));
	}

	@Test
	void asksToSignInAndLeavesThePlatformAdministratorOut() {
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var platform = new Browser(port);
		assertThat(platform.signIn("platform@prueba.example", PASSWORD).status()).isEqualTo(200);
		String path = COMPANIES + supplierId + "/catalog";

		assertThat(new Browser(port).get(path).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(platform.get(path).error()).isEqualTo("403 NOT_ALLOWED");
	}

	private Answer catalog(String query) {
		return browser.get(COMPANIES + supplierId + "/catalog" + query);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	private List<String> names(String query) {
		return content(catalog(query)).stream().map(product -> (String) product.get("name")).toList();
	}

	/** The statements that Hibernate prepares to answer the catalog, including the ones of the session. */
	private long queries(int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(content(catalog("?size=100"))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

	/** A published product of the supplier. Returns the id as the number that the answer has. */
	private Integer offer(String code, String name, String barcode, String price) {
		return insert(supplierId, code, name, barcode, price, true);
	}

	private Integer insert(Long company, String code, String name, String barcode, String price, boolean published) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock, price, published)
				VALUES (?, ?, ?, ?, 300, ?, ?) RETURNING id
				""", Integer.class, company, code, name, barcode, new BigDecimal(price), published);
	}

}
