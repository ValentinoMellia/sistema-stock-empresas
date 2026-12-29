package com.stockempresas.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Each test starts with a company that has its network, and a kiosk in it or about to be. */
class NetworkRemovalTest extends AbstractNetworkTest {

	/** What accepting does: only an invitation can be accepted. There is no operation for it yet. */
	private static final String ACCEPT = "UPDATE network_member SET status = 'ACTIVE', since = now() WHERE status = 'INVITED'";

	private Long kiosk;

	@BeforeEach
	void signInWithANetwork() {
		browser.signIn(EMAIL, PASSWORD);
		insertNetwork(companyId);
		kiosk = insertKiosk("Kiosco Norte", "30111111111");
	}

	@ParameterizedTest
	@ValueSource(strings = { "INVITED", "ACTIVE" })
	void removesAnInvitationOrAMemberAndOnlyThatOne(String status) {
		insertMember(kiosk, status);
		Long other = insertKiosk("Kiosco Sur", "30222222222");
		insertMember(other, status);

		var answer = remove(browser, kiosk, status);

		assertThat(answer.status()).isEqualTo(204);
		assertThat(answer.response().body()).isEmpty();
		assertThat(members()).singleElement().asString().startsWith(other + "|" + status);
	}

	@ParameterizedTest
	@CsvSource({ "ACTIVE, INVITED", "INVITED, ACTIVE", "REJECTED, INVITED", "REJECTED, ACTIVE", "LEFT, INVITED",
			"LEFT, ACTIVE" })
	void changesNothingWhenThePersonSawAnotherStatus(String stored, String seen) {
		insertMember(kiosk, stored);
		var before = members();

		var answer = remove(browser, kiosk, seen);

		assertThat(answer.error()).isEqualTo("409 INVALID_STATUS");
		assertThat(answer.body()).containsEntry("detail", "Esto ya cambió de estado. Mirá cómo quedó.");
		assertThat(members()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "?status=", "?status=REJECTED", "?status=LEFT", "?status=OTHER" })
	void namesTheStatusWhenItIsMissingOrWrong(String query) {
		insertMember(kiosk, "REJECTED");

		var answer = browser.send("DELETE", MEMBERS + "/" + kiosk + query, "");

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asList().singleElement().extracting("field").isEqualTo("status");
		assertThat(count("network_member")).isEqualTo(1);
	}

	@Test
	void doesNotFindWhoIsNotInTheNetwork() {
		assertThat(remove(browser, kiosk, "INVITED").error()).isEqualTo("404 NOT_FOUND");
		assertThat(remove(browser, 999_999L, "ACTIVE").error()).isEqualTo("404 NOT_FOUND");
	}

	@Test
	void stillLetsACompanyThatStoppedSellingDoIt() {
		insertMember(kiosk, "ACTIVE");
		stopSelling();

		assertThat(remove(browser, kiosk, "ACTIVE").status()).isEqualTo(204);
		assertThat(count("network_member")).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "OPERATOR", "SUPERVISOR" })
	void isOnlyForAnAdministrator(String role) {
		insertMember(kiosk, "ACTIVE");
		var other = signedIn(companyId, "otra@prueba.example", role);

		assertThat(remove(other, kiosk, "ACTIVE").error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(count("network_member")).isEqualTo(1);
	}

	@Test
	void asksToSignInWithTheCsrfTokenAndLeavesThePlatformOut() {
		insertMember(kiosk, "ACTIVE");
		var platform = signedIn(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var anonymous = new Browser(port);
		anonymous.get("/api/v1/session");

		assertThat(remove(platform, kiosk, "ACTIVE").error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(remove(anonymous, kiosk, "ACTIVE").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("DELETE", MEMBERS + "/" + kiosk + "?status=ACTIVE", "").error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(count("network_member")).isEqualTo(1);
	}

	@Test
	void doesNotTouchTheNetworkOfAnotherCompany() {
		insertMember(kiosk, "ACTIVE");
		Long other = insertCompany("Mayorista Norte", "30222222222");
		var stranger = signedIn(other, "norte@prueba.example", "ADMIN");

		assertThat(remove(stranger, kiosk, "ACTIVE").error()).isEqualTo("404 NOT_FOUND");
		insertNetwork(other);
		assertThat(remove(stranger, kiosk, "ACTIVE").error()).isEqualTo("404 NOT_FOUND");
		assertThat(count("network_member")).isEqualTo(1);
	}

	// The acceptance gets the row first: the removal waits, and then finds a member.
	@Test
	void keepsWhoAcceptedWhileTheInvitationWasBeingCancelled() {
		insertMember(kiosk, "INVITED");

		var answers = overlapping(ACCEPT, () -> remove(browser, kiosk, "INVITED"));

		assertThat(answers.getFirst().error()).isEqualTo("409 INVALID_STATUS");
		assertThat(members()).singleElement().asString().startsWith(kiosk + "|ACTIVE");
	}

	// The removal gets the row first, and cannot delete it while the table is shared: the acceptance waits.
	@Test
	void leavesNothingToAcceptOnceTheCancellationHasTheRow() {
		insertMember(kiosk, "INVITED");
		var accepted = new AtomicInteger(-1);

		var answers = overlapping("LOCK TABLE network_member IN SHARE MODE", () -> remove(browser, kiosk, "INVITED"),
				() -> {
					long limit = System.nanoTime() + 20_000_000_000L;
					while (jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'",
							Integer.class) == 0) {
						assertThat(System.nanoTime()).isLessThan(limit);
						Thread.onSpinWait();
					}
					accepted.set(jdbc.update(ACCEPT));
					return browser.get(NETWORK);
				});

		assertThat(answers.getFirst().status()).isEqualTo(204);
		assertThat(accepted).hasValue(0);
		assertThat(count("network_member")).isZero();
	}

	@Test
	void doesNotWaitForARowThatIsNeverReleased() {
		insertMember(kiosk, "ACTIVE");

		var answer = holding("SELECT company_id FROM network_member FOR UPDATE", () -> remove(browser, kiosk, "ACTIVE"));

		assertThat(answer.error()).isEqualTo("503 BUSY");
		assertThat(count("network_member")).isEqualTo(1);
	}

	private Answer remove(Browser who, Long company, String status) {
		return who.send("DELETE", MEMBERS + "/" + company + "?status=" + status, "");
	}

}
