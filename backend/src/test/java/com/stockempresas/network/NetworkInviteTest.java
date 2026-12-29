package com.stockempresas.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Each test starts with a company that has its network, and a kiosk to invite. */
class NetworkInviteTest extends AbstractNetworkTest {

	private Long kiosk;

	@BeforeEach
	void signInWithANetwork() {
		browser.signIn(EMAIL, PASSWORD);
		insertNetwork(companyId);
		kiosk = insertKiosk("Kiosco Norte", "30111111111");
	}

	@Test
	void invitesACompanyThatDoesNotSell() {
		var answer = invite(browser, kiosk);

		assertThat(answer.status()).isEqualTo(201);
		assertThat(answer.body()).isEqualTo(Map.of("companyId", kiosk.intValue(), "company", "Kiosco Norte", "type",
				"RETAILER", "status", "INVITED"));
		assertThat(members()).containsExactly(invitedNow(kiosk));
	}

	@ParameterizedTest
	@ValueSource(strings = { "OPERATOR", "SUPERVISOR" })
	void isOnlyForAnAdministrator(String role) {
		var other = signedIn(companyId, "otra@prueba.example", role);

		assertThat(invite(other, kiosk).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(count("network_member")).isZero();
	}

	@Test
	void asksToSignInWithTheCsrfTokenAndLeavesThePlatformOut() {
		var platform = signedIn(null, "platform@prueba.example", "PLATFORM_ADMIN");
		String json = "{\"companyId\":" + kiosk + "}";

		assertThat(invite(platform, kiosk).error()).isEqualTo("403 NOT_ALLOWED");
		var anonymous = new Browser(port);
		anonymous.get("/api/v1/session");
		assertThat(invite(anonymous, kiosk).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("POST", MEMBERS, json).error()).isEqualTo("403 INVALID_CSRF");
		assertThat(count("network_member")).isZero();
	}

	@Test
	void isOnlyForACompanyThatSells() {
		stopSelling();

		assertThat(invite(browser, kiosk).error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertThat(count("network_member")).isZero();
	}

	@Test
	void needsAnOwnNetwork() {
		var stranger = signedIn(insertCompany("Mayorista Norte", "30222222222"), "norte@prueba.example", "ADMIN");

		assertThat(invite(stranger, kiosk).error()).isEqualTo("404 NOT_FOUND");
		assertThat(count("network_member")).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"companyId\":null}", "{\"companyId\":\"abc\"}", "OWN" })
	void namesTheFieldOfAWrongCompany(String json) {
		var answer = browser.send("POST", MEMBERS, json.equals("OWN") ? "{\"companyId\":" + companyId + "}" : json);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asList().singleElement().extracting("field").isEqualTo("companyId");
		assertThat(count("network_member")).isZero();
	}

	@Test
	void answersTheSameForASuspendedAnUnconfirmedAndAMissingCompany() {
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", kiosk);
		Long unconfirmed = insertKiosk("Sin confirmar", "30222222222");
		jdbc.update("UPDATE app_user SET email_confirmed_at = NULL WHERE company_id = ?", unconfirmed);

		for (Long id : new Long[] { 999_999L, kiosk, unconfirmed }) {
			assertThat(invite(browser, id).error()).isEqualTo("404 NOT_FOUND");
		}
		assertThat(count("network_member")).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "INVITED", "ACTIVE" })
	void doesNotInviteTwice(String status) {
		insertMember(kiosk, status);
		var before = members();

		var answer = invite(browser, kiosk);

		assertThat(answer.error()).isEqualTo("409 ALREADY_INVITED");
		assertThat(answer.body()).containsEntry("detail", "Ya invitaste a esa empresa.");
		assertThat(members()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "REJECTED", "LEFT" })
	void invitesAgainWhoRejectedOrLeftInTheSameRow(String status) {
		insertMember(kiosk, status);
		jdbc.update("UPDATE network_member SET since = invited_at");
		clock.advance(Duration.ofDays(1));

		var answer = invite(browser, kiosk);

		assertThat(answer.status()).isEqualTo(201);
		assertThat(answer.body()).containsEntry("status", "INVITED").containsEntry("company", "Kiosco Norte");
		assertThat(members()).containsExactly(invitedNow(kiosk));
	}

	// Both find no row and try to insert it: only the primary key stops the second one.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			NONE     | LOCK TABLE network_member IN SHARE MODE
			REJECTED | SELECT company_id FROM network_member FOR UPDATE
			LEFT     | SELECT company_id FROM network_member FOR UPDATE
			""")
	void invitesOnlyOnceWhenTwoAdministratorsDoItAtOnce(String status, String lock) {
		if (!status.equals("NONE")) {
			insertMember(kiosk, status);
		}
		var colleague = signedIn(companyId, "pablo@prueba.example", "ADMIN");

		var answers = overlapping(lock, () -> invite(browser, kiosk), () -> invite(colleague, kiosk));

		assertThat(answers).filteredOn(answer -> answer.status() == 201).hasSize(1);
		assertThat(answers).filteredOn(answer -> answer.status() != 201)
			.extracting(Answer::error)
			.containsExactly("409 ALREADY_INVITED");
		assertThat(members()).containsExactly(invitedNow(kiosk));
	}

	// Nobody releases the row: the wait ends, as with a product.
	@Test
	void doesNotWaitForARowThatIsNeverReleased() {
		insertMember(kiosk, "REJECTED");

		var answers = holding("SELECT company_id FROM network_member FOR UPDATE", () -> invite(browser, kiosk));

		assertThat(answers.error()).isEqualTo("503 BUSY");
	}

	private String invitedNow(Long company) {
		return company + "|INVITED|" + Timestamp.from(clock.instant()).getTime() + "|no date";
	}

}
