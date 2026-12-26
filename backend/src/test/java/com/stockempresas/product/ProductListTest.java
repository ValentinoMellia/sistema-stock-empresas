package com.stockempresas.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import java.math.BigDecimal;
import java.util.ArrayList;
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

class ProductListTest extends AbstractApiTest {

	private static final String PRODUCTS = "/api/v1/products";

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@BeforeEach
	void signIn() {
		jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
	}

	@Test
	void answersEachProductAsItIsShownAlone() {
		var id = product("G-225", "Gaseosa cola", 10);

		var answer = list("");

		assertThat(answer.status()).isEqualTo(200);
		assertThat(content(answer)).containsExactly(browser.get(PRODUCTS + "/" + id).body());
		assertThat(answer.body()).containsOnlyKeys("content", "page")
			.containsEntry("page", Map.of("size", 20, "number", 0, "totalElements", 1, "totalPages", 1));
	}

	// A page of 100 holds every product, so Spring Data does not ask for the total.
	@Test
	void usesTheSameQueriesForOneAndForFiftyProducts() {
		products(1);
		long one = queries("?size=100", 1);

		products(2, 50);

		assertThat(queries("?size=100", 50)).isEqualTo(one);
	}

	@Test
	void usesTheSameQueriesWhenThereAreMorePages() {
		products(21);
		long few = queries("?size=20", 20);

		products(22, 50);

		assertThat(queries("?size=20", 20)).isEqualTo(few);
	}

	// The ids are inserted backwards, so the order of the rows on disk is not the order of the ids.
	@Test
	void showsEveryProductOnceWhenNamesRepeat() {
		for (int id = 1045; id > 1000; id--) {
			jdbc.update("INSERT INTO product (id, company_id, code, name) VALUES (?, ?, ?, ?)", id, companyId, "C-" + id,
					"Name " + id % 3);
		}

		var seen = new ArrayList<Object>();
		for (int page = 0; page < 3; page++) {
			seen.addAll(values(list("?page=" + page), "id"));
		}

		assertThat(seen).isEqualTo(jdbc.queryForList("SELECT id::int FROM product ORDER BY name, id", Integer.class));
		assertThat(list("?page=3").body()).containsEntry("content", List.of());
		assertThat(values(list("?sort=stock,desc&size=100"), "id"))
			.isEqualTo(jdbc.queryForList("SELECT id::int FROM product ORDER BY id", Integer.class));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			''               | B C A D
			?sort=           | B C A D
			?sort=name,asc   | B C A D
			?sort=name,desc  | D A C B
			?sort=code,asc   | A B C D
			?sort=code,desc  | D C B A
			?sort=stock,asc  | C D B A
			?sort=stock,desc | A B D C
			?sort=price,asc  | D A B C
			?sort=price,desc | A D B C
			""")
	void sortsByEachAllowedField(String query, String codes) {
		insert(companyId, "A", "Cccc", null, 40, 0, "20.00", false);
		insert(companyId, "B", "Aaaa", null, 30, 0, null, false);
		insert(companyId, "C", "Bbbb", null, 10, 0, null, false);
		insert(companyId, "D", "Dddd", null, 20, 0, "10.50", false);

		assertThat(values(list(query), "code")).containsExactly((Object[]) codes.split(" "));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			sort | ?sort=companyId,asc
			sort | ?sort=name,otro
			sort | ?sort=name
			sort | ?sort=name,asc,id
			sort | ?sort=name,asc&sort=code,asc
			size | ?size=0
			size | ?size=101
			size | ?size=abc
			page | ?page=-1
			page | ?page=1000001
			page | ?page=abc
			""")
	void namesTheWrongFieldOfThePage(String field, String query) {
		var answer = list(query);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asInstanceOf(LIST)
			.singleElement()
			.extracting("field")
			.isEqualTo(field);
	}

	@Test
	void acceptsTheLargestPageAndSize() {
		products(1);

		assertThat(list("?size=100").status()).isEqualTo(200);
		assertThat(list("?size=1").status()).isEqualTo(200);
		assertThat(list("?page=1000000&size=100").body()).containsEntry("content", List.of());
	}

	@Test
	void neverShowsTheProductsOfAnotherCompany() {
		Long another = insertCompany("Kiosco de prueba", "30999999992");
		insert(another, "A", "Theirs", "4006381333931", 1, 0, null, false);
		insert(companyId, "A", "Mine", "4006381333931", 1, 0, null, false);

		for (String query : List.of("", "?companyId=" + another, "?sort=code,asc&companyId=" + another)) {
			assertThat(values(list(query), "name")).containsExactly("Mine");
		}
	}

	@Test
	void asksToSignInAndLeavesThePlatformAdministratorOut() {
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var platform = new Browser(port);
		assertThat(platform.signIn("platform@prueba.example", PASSWORD).status()).isEqualTo(200);

		assertThat(new Browser(port).get(PRODUCTS).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(platform.get(PRODUCTS).error()).isEqualTo("403 NOT_ALLOWED");
	}

	private Answer list(String query) {
		return browser.get(PRODUCTS + query);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	private List<Object> values(Answer answer, String field) {
		return content(answer).stream().map(product -> product.get(field)).toList();
	}

	/** The statements that Hibernate prepares to answer the list, including the ones of the session. */
	private long queries(String query, int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(content(list(query))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

	private void products(int upTo) {
		products(1, upTo);
	}

	private void products(int from, int upTo) {
		for (int number = from; number <= upTo; number++) {
			product("C-" + number, "Product " + number, number);
		}
	}

	private Integer product(String code, String name, int stock) {
		return insert(companyId, code, name, null, stock, 0, null, false);
	}

	/** Returns the id as the number that the answer has. */
	private Integer insert(Long company, String code, String name, String barcode, int stock, int reserved, String price,
			boolean published) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock, reserved, price, published)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
				""", Integer.class, company, code, name, barcode, stock, reserved,
				price == null ? null : new BigDecimal(price), published);
	}

}
