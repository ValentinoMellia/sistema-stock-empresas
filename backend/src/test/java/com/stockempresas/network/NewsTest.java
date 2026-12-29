package com.stockempresas.network;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/**
 * Each test starts with the distributor of the test, with its network, and a kiosk that is in it.
 * "browser" is the distributor and "kiosk" an administrator of the other company.
 */
class NewsTest extends AbstractNetworkTest {

	private static final String NEWS = "/api/v1/news";

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private Long network;

	private Long kioskId;

	private Browser kiosk;

	private int products;

	@BeforeEach
	void signInBothCompanies() {
		browser.signIn(EMAIL, PASSWORD);
		network = insertNetwork(companyId);
		kioskId = insertCompany("Kiosco Norte", "30111111111");
		jdbc.update("UPDATE company SET type = 'RETAILER', sells_to_companies = false WHERE id = ?", kioskId);
		kiosk = signedIn(kioskId, "pedro@prueba.example", "ADMIN");
		insertMember(kioskId, "ACTIVE");
	}

	@Test
	void showsThePublicationThePriceAndTheWithdrawalOfAProductAndNothingElse() {
		Long water = insertProduct(companyId, "Agua", "850.00");
		publish(water, true, 0);
		changePrice(water, "900.00", 1);
		publish(water, false, 2);

		var rows = content(kiosk.get(NEWS));

		assertThat(rows).containsExactly(row(rows.get(0), "WITHDRAWN", null, null),
				row(rows.get(1), "PRICE", 850.0, 900.0), row(rows.get(2), "PUBLISHED", null, 850.0));
		assertThat(rows).extracting(row -> row.get("id"))
			.containsExactlyElementsOf(jdbc.queryForList("SELECT id::int FROM catalog_change ORDER BY id DESC",
					Integer.class));
	}

	@Test
	void doesNotTellAboutAProductThatIsNotPublished() {
		changePrice(insertProduct(companyId, "Agua", "850.00"), "900.00", 0);

		assertThat(content(kiosk.get(NEWS))).isEmpty();
		assertThat(count("catalog_change")).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "INVITED", "REJECTED", "LEFT", "NONE" })
	void showsNothingToWhoIsNotAMember(String status) {
		offer("Agua");
		jdbc.update("DELETE FROM network_member");
		if (!"NONE".equals(status)) {
			insertMember(kioskId, status);
		}

		assertThat(content(kiosk.get(NEWS))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "sells_to_companies = false",
			"suspended_at = now(), suspension_reason = 'Falta de pago'" })
	void hidesTheSupplierThatDoesNotSellOrIsSuspendedUntilItComesBack(String change) {
		offer("Agua");
		jdbc.update("UPDATE company SET " + change + " WHERE id = ?", companyId);

		assertThat(content(kiosk.get(NEWS))).isEmpty();

		jdbc.update("UPDATE company SET sells_to_companies = true, suspended_at = null, suspension_reason = null "
				+ "WHERE id = ?", companyId);

		assertThat(content(kiosk.get(NEWS))).hasSize(1);
	}

	@Test
	void countsAsNewOnlyWhatComesAfterAccepting() {
		jdbc.update("UPDATE network_member SET status = 'INVITED', since = null");
		offer("Agua");
		assertThat(kiosk.send("POST", "/api/v1/memberships/" + network + "/accept", "").status()).isEqualTo(200);
		offer("Soda");

		assertThat(content(kiosk.get(NEWS))).extracting(row -> row.get("product") + " " + row.get("isNew"))
			.containsExactly("Soda true", "Agua false");
	}

	@ParameterizedTest
	@ValueSource(strings = { "OPERATOR", "SUPERVISOR" })
	void isSeenByTheWholeCompany(String role) {
		offer("Agua");

		assertThat(content(signedIn(kioskId, "otra@prueba.example", role).get(NEWS))).hasSize(1);
	}

	@Test
	void showsOnlyTheNetworkAskedFor() {
		offer("Agua");
		Long other = supplier("Mayorista Sur", "30222222222");
		insertNotice(other, "Yerba");

		assertThat(content(kiosk.get(NEWS))).hasSize(2);
		assertThat(content(kiosk.get(NEWS + "?networkId=" + network))).extracting(row -> row.get("product"))
			.containsExactly("Agua");
	}

	@ParameterizedTest
	@ValueSource(strings = { "INVITED", "REJECTED", "LEFT", "NONE" })
	void doesNotFindTheNetworkWhereTheCompanyIsNotAMember(String status) {
		Long foreign = insertNetwork(insertCompany("Ajena", "30222222222"));
		if (!"NONE".equals(status)) {
			jdbc.update("INSERT INTO network_member (network_id, company_id, status) VALUES (?, ?, ?)", foreign,
					kioskId, status);
		}

		var known = kiosk.get(NEWS + "?networkId=" + foreign);
		var unknown = kiosk.get(NEWS + "?networkId=999999");

		assertThat(known.error()).isEqualTo("404 NOT_FOUND");
		assertThat(unknown.error()).isEqualTo("404 NOT_FOUND");
		assertThat(unknown.body().get("detail")).isEqualTo(known.body().get("detail"));
	}

	// The hidden supplier gave the newest notices: filtering after paging would leave holes.
	@Test
	void pagesTheNoticesOfEverySupplierThatIsShown() {
		Long other = supplier("Mayorista Sur", "30222222222");
		Long hidden = supplier("Mayorista Oeste", "30333333333");
		insertNotice(companyId, "Uno");
		insertNotice(other, "Dos");
		insertNotice(companyId, "Tres");
		insertNotice(hidden, "Oculto");
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", hidden);

		var first = kiosk.get(NEWS + "?size=2");
		var second = kiosk.get(NEWS + "?size=2&page=1");

		assertThat(content(first)).extracting(row -> row.get("product") + " " + row.get("company"))
			.containsExactly("Tres Distribuidora de prueba", "Dos Mayorista Sur");
		assertThat(content(second)).extracting(row -> row.get("product")).containsExactly("Uno");
		assertThat(second.body().get("page"))
			.isEqualTo(Map.of("size", 2, "number", 1, "totalElements", 3, "totalPages", 2));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			sort      | ?sort=id,asc
			size      | ?size=101
			page      | ?page=-1
			networkId | ?networkId=abc
			""")
	void namesTheWrongField(String field, String query) {
		var answer = kiosk.get(NEWS + query);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asList().singleElement().extracting("field").isEqualTo(field);
	}

	@Test
	void asksToSignInAndLeavesThePlatformOut() {
		var platform = signedIn(null, "platform@prueba.example", "PLATFORM_ADMIN");

		assertThat(platform.get(NEWS).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(new Browser(port).get(NEWS).error()).isEqualTo("401 SESSION_REQUIRED");
	}

	// A page of 100 holds every notice, so Spring Data does not ask for the total.
	@Test
	void usesTheSameQueriesForOneAndForFiftyNoticesAndForOneAndSeveralSuppliers() {
		insertNotice(companyId, "Uno");
		long one = queries(1);

		for (int number = 2; number <= 47; number++) {
			insertNotice(companyId, "Uno");
		}
		for (int number = 1; number <= 3; number++) {
			insertNotice(supplier("Mayorista " + number, "3000000000" + number), "Dos");
		}

		assertThat(queries(50)).isEqualTo(one);
	}

	/** Another company that sells, with its network, where the kiosk is a member. */
	private Long supplier(String name, String cuit) {
		Long company = insertCompany(name, cuit);
		insertUser(company, cuit + "@prueba.example", "ADMIN");
		jdbc.update("""
				INSERT INTO network_member (network_id, company_id, status, since)
				VALUES (?, ?, 'ACTIVE', now())
				""", insertNetwork(company), kioskId);
		return company;
	}

	/** Not published, in version 0. */
	private Long insertProduct(Long company, String name, String price) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, stock, price)
				VALUES (?, ?, ?, 300, ?::numeric) RETURNING id
				""", Long.class, company, "C-" + products++, name, price);
	}

	/** A notice written directly, for a company that does not use the API in the test. */
	private void insertNotice(Long company, String name) {
		jdbc.update("""
				INSERT INTO catalog_change (company_id, product_id, type, name, new_price, visible, user_id)
				VALUES (?, ?, 'PUBLISHED', ?, 10, true, (SELECT min(id) FROM app_user WHERE company_id = ?))
				""", company, insertProduct(company, name, "10"), name, company);
	}

	/** The distributor publishes a new product, which leaves one notice. */
	private void offer(String name) {
		publish(insertProduct(companyId, name, "850.00"), true, 0);
	}

	private void publish(Long product, boolean published, int version) {
		assertThat(browser
			.send("PUT", "/api/v1/products/" + product + "/publication",
					"{\"published\":" + published + ",\"version\":" + version + "}")
			.status()).isEqualTo(200);
	}

	private void changePrice(Long product, String price, int version) {
		assertThat(browser
			.send("PUT", "/api/v1/products/" + product + "/price",
					"{\"price\":" + price + ",\"version\":" + version + "}")
			.status()).isEqualTo(200);
	}

	/** Every field that a row has: no stock, internal code or person. */
	private Map<String, Object> row(Map<String, Object> actual, String type, Double oldPrice, Double newPrice) {
		Map<String, Object> expected = new HashMap<>(Map.of("id", actual.get("id"), "type", type, "product", "Agua",
				"company", "Distribuidora de prueba", "isNew", true, "createdAt", clock.instant().toString()));
		expected.put("oldPrice", oldPrice);
		expected.put("newPrice", newPrice);
		return expected;
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	/** The statements that Hibernate prepares to answer the list, including the ones of the session. */
	private long queries(int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(content(kiosk.get(NEWS + "?size=100"))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

}
