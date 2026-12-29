package com.stockempresas.network;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

abstract class AbstractNetworkTest extends AbstractApiTest {

	static final String NETWORK = "/api/v1/network";

	Answer createNetwork(Browser who, String json) {
		return who.send("POST", NETWORK, json);
	}

	/** Another person of the company of the test, or of another one, already signed in. */
	Browser signedIn(Long company, String email, String role) {
		insertUser(company, email, role);
		var other = new Browser(port);
		assertThat(other.signIn(email, PASSWORD).status()).isEqualTo(200);
		return other;
	}

	long count(String table) {
		return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
	}

	void stopSelling() {
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", companyId);
	}

}
