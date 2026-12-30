package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Sol suspends one of the two companies while a purchase is in progress. The pauses themselves have their own tests. */
class SuspensionTest extends AbstractPurchaseTest {

	private Browser sol;

	@BeforeEach
	void signInToThePlatform() {
		insertUser(null, "sol@prueba.example", "PLATFORM_ADMIN");
		sol = signedIn("sol@prueba.example");
	}

	@Test
	void anAcceptedPurchaseWaitsWithItsReservationAndGoesOn() {
		assertThat(order().status()).isEqualTo(201);
		Long id = jdbc.queryForObject("SELECT id FROM purchase", Long.class);
		assertThat(browser.send("POST", PURCHASES + "/" + id + "/accept", "{\"version\":0}").status()).isEqualTo(200);
		String reserved = "SODA|100|22|0,CHIPS|50|0|0";
		assertProducts(reserved);

		changeCompany("suspend", kiosk, "{\"reason\":\"Falta de pago\"}");

		assertThat(dispatch(id).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		assertThat(rows("SELECT status FROM purchase")).containsExactly("ACCEPTED");
		assertProducts(reserved);

		changeCompany("reactivate", kiosk, "");

		assertThat(dispatch(id).status()).isEqualTo(201);
		assertThat(rows("SELECT status FROM purchase")).containsExactly("DISPATCHED");
		assertProducts("SODA|98|20|0,CHIPS|50|0|0");
	}

	@Test
	void aSuspendedCompanyGetsNoPurchases() {
		changeCompany("suspend", companyId, "{\"reason\":\"Falta de pago\"}");

		assertThat(order().status()).isGreaterThanOrEqualTo(400);
		assertThat(rows("SELECT id::text FROM purchase")).isEmpty();

		changeCompany("reactivate", companyId, "");

		assertThat(order().status()).isEqualTo(201);
	}

	private void changeCompany(String action, Long company, String json) {
		assertThat(sol.send("POST", "/api/v1/platform/companies/" + company + "/" + action, json).status())
			.isEqualTo(200);
	}

	/** Pedro asks the distributor for two sodas. */
	private Answer order() {
		return pedro.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", PURCHASES, "{\"supplierId\":"
				+ companyId + ",\"lines\":[{\"productId\":" + soda + ",\"quantity\":2,\"seenPrice\":1500}]}");
	}

	private Answer dispatch(Long id) {
		return browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
				PURCHASES + "/" + id + "/dispatch", "{\"version\":1}");
	}

}
