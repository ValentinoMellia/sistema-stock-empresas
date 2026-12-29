package com.stockempresas.network;

import static org.assertj.core.api.Assertions.assertThat;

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

/** The networks of other companies where the company of the test is. */
class MembershipListTest extends AbstractNetworkTest {

	private static final String MEMBERSHIPS = "/api/v1/memberships";

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@BeforeEach
	void signIn() {
		browser.signIn(EMAIL, PASSWORD);
	}

	@Test
	void showsTheNetworkItsOwnerTheStatusAndSinceWhen() {
		Long network = invitedBy("Mayorista Norte", "30111111111", "ACTIVE");
		jdbc.update("UPDATE network_member SET since = '2026-03-01T10:00:00Z'");

		assertThat(content(list(""))).containsExactly(Map.of("networkId", network.intValue(), "network", "Avisos",
				"company", "Mayorista Norte", "status", "ACTIVE", "since", "2026-03-01T10:00:00Z"));
	}

	@Test
	void showsTheNewestInvitationFirstAndUntiesByNetwork() {
		Long first = invitedBy("Uno", "30111111111", "INVITED");
		Long second = invitedBy("Dos", "30222222222", "ACTIVE");
		Long third = invitedBy("Tres", "30333333333", "LEFT");
		jdbc.update("UPDATE network_member SET invited_at = '2026-01-01T00:00:00Z'");
		jdbc.update("UPDATE network_member SET invited_at = '2026-02-01T00:00:00Z' WHERE network_id = ?", third);

		assertThat(content(list(""))).extracting(row -> row.get("networkId"))
			.containsExactly(third.intValue(), first.intValue(), second.intValue());
	}

	// Who is suspended is no longer visible to others, but its network still says whose it is.
	@Test
	void namesASuspendedOwner() {
		invitedBy("Mayorista Norte", "30111111111", "INVITED");
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id <> ?",
				companyId);

		assertThat(content(list(""))).extracting(row -> row.get("company")).containsExactly("Mayorista Norte");
		assertThat(content(list("")).getFirst()).containsEntry("since", null);
	}

	@ParameterizedTest
	@ValueSource(strings = { "INVITED", "ACTIVE", "REJECTED", "LEFT" })
	void filtersByStatus(String status) {
		int number = 0;
		for (String each : List.of("INVITED", "ACTIVE", "REJECTED", "LEFT")) {
			invitedBy(each, "3000000000" + number++, each);
		}

		assertThat(content(list("?status=" + status))).extracting(row -> row.get("company")).containsExactly(status);
		assertThat(content(list(""))).hasSize(4);
		assertThat(content(list("?status="))).hasSize(4);
	}

	@Test
	void comesInPages() {
		for (int number = 1; number <= 3; number++) {
			invitedBy("Mayorista " + number, "3000000000" + number, "INVITED");
		}
		jdbc.update("UPDATE network_member SET invited_at = '2026-01-01T00:00:00Z'");

		var second = list("?size=2&page=1");

		assertThat(content(second)).extracting(row -> row.get("company")).containsExactly("Mayorista 3");
		assertThat(second.body().get("page"))
			.isEqualTo(Map.of("size", 2, "number", 1, "totalElements", 3, "totalPages", 2));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			status | ?status=OTHER
			sort   | ?sort=network,asc
			size   | ?size=101
			page   | ?page=-1
			""")
	void namesTheWrongField(String field, String query) {
		var answer = list(query);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asList().singleElement().extracting("field").isEqualTo(field);
	}

	@ParameterizedTest
	@ValueSource(strings = { "OPERATOR", "SUPERVISOR" })
	void isSeenByTheWholeCompanyEvenIfItDoesNotSell(String role) {
		invitedBy("Mayorista Norte", "30111111111", "INVITED");
		stopSelling();
		var other = signedIn(companyId, "otra@prueba.example", role);

		assertThat(content(other.get(MEMBERSHIPS))).hasSize(1);
	}

	@Test
	void asksToSignInAndLeavesThePlatformOut() {
		var platform = signedIn(null, "platform@prueba.example", "PLATFORM_ADMIN");

		assertThat(platform.get(MEMBERSHIPS).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(new Browser(port).get(MEMBERSHIPS).error()).isEqualTo("401 SESSION_REQUIRED");
	}

	@Test
	void showsNothingOfAnotherCompany() {
		invitedBy("Mayorista Norte", "30111111111", "INVITED");
		var stranger = signedIn(insertCompany("Ajena", "30222222222"), "ajena@prueba.example", "ADMIN");

		assertThat(content(stranger.get(MEMBERSHIPS))).isEmpty();
		assertThat(content(list(""))).hasSize(1);
	}

	// A page of 100 holds every row, so Spring Data does not ask for the total.
	@Test
	void usesTheSameQueriesForOneAndForFiftyNetworks() {
		invitedBy("Mayorista 1", "30000001001", "INVITED");
		long one = queries(1);

		for (int number = 2; number <= 50; number++) {
			invitedBy("Mayorista " + number, "3000000" + (1000 + number), "INVITED");
		}

		assertThat(queries(50)).isEqualTo(one);
	}

	/** Another company with its network, where the company of the test has a row. Returns the network. */
	private Long invitedBy(String name, String cuit, String status) {
		Long network = insertNetwork(insertCompany(name, cuit));
		jdbc.update("""
				INSERT INTO network_member (network_id, company_id, status, since)
				VALUES (?, ?, ?, CASE WHEN ? = 'ACTIVE' THEN now() END)
				""", network, companyId, status, status);
		return network;
	}

	private Answer list(String query) {
		return browser.get(MEMBERSHIPS + query);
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
		assertThat(content(list("?size=100"))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

}
