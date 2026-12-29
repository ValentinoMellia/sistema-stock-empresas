package com.stockempresas.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/**
 * Each test starts with the distributor of the test, with its network, and a kiosk whose administrator
 * answers. "browser" is the distributor and "kiosk" the other company.
 */
class MembershipTest extends AbstractNetworkTest {

	private static final String MEMBERSHIPS = "/api/v1/memberships";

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
	}

	@Test
	void acceptsAnInvitation() {
		insertMember(kioskId, "INVITED");

		var answer = act(kiosk, "accept");

		assertAnswer(answer, "ACTIVE", clock.instant().toString());
		assertThat(row()).isEqualTo("ACTIVE|" + clock.instant().getEpochSecond() + "|0");
	}

	@Test
	void rejectsAnInvitation() {
		insertMember(kioskId, "INVITED");

		var answer = act(kiosk, "reject");

		assertAnswer(answer, "REJECTED", null);
		assertThat(row()).isEqualTo("REJECTED|no date|0");
	}

	@Test
	void leavesANetwork() {
		insertMember(kioskId, "ACTIVE");

		var answer = act(kiosk, "leave");

		assertAnswer(answer, "LEFT", null);
		assertThat(row()).isEqualTo("LEFT|no date|0");
	}

	@ParameterizedTest
	@CsvSource({ "accept, ACTIVE", "accept, REJECTED", "accept, LEFT", "reject, ACTIVE", "reject, REJECTED",
			"reject, LEFT", "leave, INVITED", "leave, REJECTED", "leave, LEFT" })
	void changesNothingWhenTheStatusDoesNotAllowIt(String action, String status) {
		insertMember(kioskId, status);
		var before = row();

		var answer = act(kiosk, action);

		assertThat(answer.error()).isEqualTo("409 INVALID_STATUS");
		assertThat(row()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "accept", "reject", "leave" })
	void doesNotFindTheNetworkThatDidNotInviteTheCompany(String action) {
		insertMember(kioskId, "leave".equals(action) ? "ACTIVE" : "INVITED");
		var before = row();
		var stranger = signedIn(insertCompany("Ajena", "30222222222"), "ajena@prueba.example", "ADMIN");

		var notInvited = act(stranger, action);
		var noNetwork = kiosk.send("POST", MEMBERSHIPS + "/999999/" + action, "");

		assertThat(notInvited.error()).isEqualTo("404 NOT_FOUND");
		assertThat(noNetwork.error()).isEqualTo("404 NOT_FOUND");
		assertThat(noNetwork.body().get("detail")).isEqualTo(notInvited.body().get("detail"));
		assertThat(row()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "OPERATOR", "SUPERVISOR" })
	void isOnlyForAnAdministratorButTheOthersSeeTheList(String role) {
		insertMember(kioskId, "INVITED");
		var other = signedIn(kioskId, "otra@prueba.example", role);

		for (String action : List.of("accept", "reject", "leave")) {
			assertThat(act(other, action).error()).isEqualTo("403 NOT_ALLOWED");
		}
		assertThat(row()).startsWith("INVITED");
		assertThat(other.get(MEMBERSHIPS).status()).isEqualTo(200);
	}

	@Test
	void asksToSignInWithTheCsrfTokenAndLeavesThePlatformOut() {
		insertMember(kioskId, "INVITED");
		var platform = signedIn(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var anonymous = new Browser(port);
		anonymous.get("/api/v1/session");

		assertThat(act(platform, "accept").error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(act(anonymous, "accept").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(kiosk.sendWithoutCsrf("POST", MEMBERSHIPS + "/" + network + "/accept", "").error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(row()).startsWith("INVITED");
	}

	// Both wait for the row: the second one finds what the first one left.
	@Test
	void letsOnlyOneWinWhenAcceptingAndRejectingAtOnce() {
		insertMember(kioskId, "INVITED");
		var colleague = signedIn(kioskId, "pablo@prueba.example", "ADMIN");

		var answers = overlapping("SELECT company_id FROM network_member FOR UPDATE", () -> act(kiosk, "accept"),
				() -> act(colleague, "reject"));

		assertThat(answers).filteredOn(answer -> answer.status() == 200).hasSize(1);
		assertThat(answers).filteredOn(answer -> answer.status() != 200)
			.extracting(Answer::error)
			.containsExactly("409 INVALID_STATUS");
		var winner = answers.stream().filter(answer -> answer.status() == 200).findFirst().orElseThrow();
		assertThat(row()).startsWith((String) winner.body().get("status"));
	}

	// The acceptance gets the row first and cannot save while the table is shared: the cancellation waits.
	@Test
	void keepsTheMemberWhenItAcceptsJustBeforeTheCancellation() {
		insertMember(kioskId, "INVITED");

		var answers = overlapping("LOCK TABLE network_member IN SHARE MODE", () -> act(kiosk, "accept"),
				afterALockWait(this::cancel));

		assertThat(answers.get(0).status()).isEqualTo(200);
		assertThat(answers.get(1).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(row()).startsWith("ACTIVE");
	}

	@Test
	void findsNothingWhenTheCancellationComesJustBeforeAccepting() {
		insertMember(kioskId, "INVITED");

		var answers = overlapping("LOCK TABLE network_member IN SHARE MODE", this::cancel,
				afterALockWait(() -> act(kiosk, "accept")));

		assertThat(answers.get(0).status()).isEqualTo(204);
		assertThat(answers.get(1).error()).isEqualTo("404 NOT_FOUND");
		assertThat(count("network_member")).isZero();
	}

	// What makes a notice "new" is having a greater id than the last one seen.
	@Test
	void countsAsSeenOnlyTheNoticesGivenBeforeAccepting() {
		insertMember(kioskId, "INVITED");
		long before = giveANotice(browser, companyId);
		var other = signedIn(insertCompany("Otro proveedor", "30222222222"), "otro@prueba.example", "ADMIN");
		giveANotice(other, jdbc.queryForObject("SELECT id FROM company WHERE cuit = '30222222222'", Long.class));

		act(kiosk, "accept");
		long after = giveANotice(browser, companyId);

		assertThat(lastSeen()).isEqualTo(before).isLessThan(after);
	}

	@Test
	void forgetsNothingAsNewWhenItComesBack() {
		insertMember(kioskId, "INVITED");
		act(kiosk, "accept");
		act(kiosk, "leave");
		long meanwhile = giveANotice(browser, companyId);

		assertThat(invite(browser, kioskId).status()).isEqualTo(201);
		assertThat(act(kiosk, "accept").status()).isEqualTo(200);

		assertThat(count("network_member")).isEqualTo(1);
		assertThat(lastSeen()).isEqualTo(meanwhile);
	}

	private Answer act(Browser who, String action) {
		return who.send("POST", MEMBERSHIPS + "/" + network + "/" + action, "");
	}

	private Answer cancel() {
		return browser.send("DELETE", MEMBERS + "/" + kioskId + "?status=INVITED", "");
	}

	/** For the second request of overlapping: it starts once the first one is already waiting. */
	private Supplier<Answer> afterALockWait(Supplier<Answer> request) {
		return () -> {
			long limit = System.nanoTime() + 20_000_000_000L;
			while (jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'",
					Integer.class) == 0) {
				assertThat(System.nanoTime()).isLessThan(limit);
				Thread.onSpinWait();
			}
			return request.get();
		};
	}

	/** A new product with its price, which leaves one notice. Returns the id of that notice. */
	private long giveANotice(Browser who, Long company) {
		int number = products++;
		assertThat(who.send("POST", "/api/v1/products",
				"{\"code\":\"P" + number + "\",\"name\":\"Product\",\"barcode\":\"" + List.of("96385074", "2000000000015",
						"2000000000022").get(number) + "\",\"price\":10}")
			.status()).isEqualTo(201);
		return jdbc.queryForObject("SELECT max(id) FROM catalog_change WHERE company_id = ?", Long.class, company);
	}

	private long lastSeen() {
		return jdbc.queryForObject("SELECT last_seen_id FROM network_member", Long.class);
	}

	/** Status, since when in seconds, and the last notice seen. */
	private String row() {
		return jdbc.queryForObject("""
				SELECT concat_ws('|', status, coalesce(extract(epoch from since)::bigint::text, 'no date'), last_seen_id)
				FROM network_member
				""", String.class);
	}

	private void assertAnswer(Answer answer, String status, String since) {
		assertThat(answer.status()).isEqualTo(200);
		Map<String, Object> expected = new HashMap<>(Map.of("networkId", network.intValue(), "network",
				"Avisos", "company", "Distribuidora de prueba", "status", status));
		expected.put("since", since);
		assertThat(answer.body()).isEqualTo(expected);
	}

}
