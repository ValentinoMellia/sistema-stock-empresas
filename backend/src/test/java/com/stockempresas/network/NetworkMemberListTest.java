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

class NetworkMemberListTest extends AbstractNetworkTest {

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@BeforeEach
	void signInWithANetwork() {
		browser.signIn(EMAIL, PASSWORD);
		insertNetwork(companyId);
	}

	@Test
	void showsTheNewestInvitationFirstAndUntiesByCompany() {
		Long first = insertKiosk("Kiosco Uno", "30111111111");
		Long second = insertKiosk("Kiosco Dos", "30222222222");
		Long third = insertKiosk("Kiosco Tres", "30333333333");
		insertMember(second, "ACTIVE");
		insertMember(first, "INVITED");
		insertMember(third, "REJECTED");
		jdbc.update("UPDATE network_member SET invited_at = '2026-01-01T00:00:00Z'");
		jdbc.update("UPDATE network_member SET invited_at = '2026-02-01T00:00:00Z' WHERE company_id = ?", third);

		var rows = content(list(""));

		assertThat(rows).containsExactly(row(third, "Kiosco Tres", "REJECTED"), row(first, "Kiosco Uno", "INVITED"),
				row(second, "Kiosco Dos", "ACTIVE"));
	}

	// Who is suspended is no longer visible to others, but stays in the network with its name.
	@Test
	void keepsASuspendedMemberWithItsName() {
		Long kiosk = insertKiosk("Kiosco Norte", "30111111111");
		insertMember(kiosk, "ACTIVE");
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", kiosk);

		assertThat(content(list(""))).containsExactly(row(kiosk, "Kiosco Norte", "ACTIVE"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "INVITED", "ACTIVE", "REJECTED", "LEFT" })
	void filtersByStatus(String status) {
		int number = 0;
		for (String each : List.of("INVITED", "ACTIVE", "REJECTED", "LEFT")) {
			insertMember(insertKiosk(each, "3000000000" + number++), each);
		}

		assertThat(content(list("?status=" + status))).extracting(row -> row.get("company")).containsExactly(status);
		assertThat(content(list(""))).hasSize(4);
		assertThat(content(list("?status="))).hasSize(4);
	}

	@Test
	void comesInPages() {
		for (int number = 1; number <= 3; number++) {
			insertMember(insertKiosk("Kiosco " + number, "3000000000" + number), "INVITED");
		}

		var second = list("?size=2&page=1");

		assertThat(content(second)).extracting(row -> row.get("company")).containsExactly("Kiosco 1");
		assertThat(second.body().get("page"))
			.isEqualTo(Map.of("size", 2, "number", 1, "totalElements", 3, "totalPages", 2));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			status | ?status=OTHER
			sort   | ?sort=company,asc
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
	void isSeenByTheWholeCompanyEvenIfItNoLongerSells(String role) {
		insertMember(insertKiosk("Kiosco Norte", "30111111111"), "INVITED");
		stopSelling();
		var other = signedIn(companyId, "otra@prueba.example", role);

		assertThat(content(other.get(MEMBERS))).hasSize(1);
	}

	@Test
	void asksToSignInAndLeavesThePlatformOut() {
		var platform = signedIn(null, "platform@prueba.example", "PLATFORM_ADMIN");

		assertThat(platform.get(MEMBERS).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(new Browser(port).get(MEMBERS).error()).isEqualTo("401 SESSION_REQUIRED");
	}

	@Test
	void showsNothingOfTheNetworkOfAnotherCompany() {
		insertMember(insertKiosk("Kiosco Norte", "30111111111"), "INVITED");
		Long other = insertCompany("Mayorista Norte", "30222222222");
		var stranger = signedIn(other, "norte@prueba.example", "ADMIN");

		assertThat(stranger.get(MEMBERS).error()).isEqualTo("404 NOT_FOUND");
		insertNetwork(other);
		assertThat(content(stranger.get(MEMBERS))).isEmpty();
		assertThat(content(list(""))).hasSize(1);
	}

	// A page of 100 holds every member, so Spring Data does not ask for the total.
	@Test
	void usesTheSameQueriesForOneAndForFiftyMembers() {
		insertMember(insertKiosk("Kiosco 1", "30000001001"), "INVITED");
		long one = queries(1);

		for (int number = 2; number <= 50; number++) {
			insertMember(insertKiosk("Kiosco " + number, "3000000" + (1000 + number)), "INVITED");
		}

		assertThat(queries(50)).isEqualTo(one);
	}

	private Answer list(String query) {
		return browser.get(MEMBERS + query);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	private Map<String, Object> row(Long company, String name, String status) {
		return Map.of("companyId", company.intValue(), "company", name, "type", "RETAILER", "status", status);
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
