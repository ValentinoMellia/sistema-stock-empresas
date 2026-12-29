package com.stockempresas.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

abstract class AbstractNetworkTest extends AbstractApiTest {

	static final String NETWORK = "/api/v1/network";

	static final String MEMBERS = NETWORK + "/members";

	@Autowired
	private TransactionTemplate transaction;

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

	Answer invite(Browser who, Long company) {
		return who.send("POST", MEMBERS, "{\"companyId\":" + company + "}");
	}

	/** The answer to a request made while a transaction keeps the locks of the SQL. */
	Answer holding(String sql, Supplier<Answer> request) {
		return transaction.execute(status -> {
			jdbc.execute(sql);
			return CompletableFuture.supplyAsync(request).orTimeout(20, TimeUnit.SECONDS).join();
		});
	}

	/** For the second request of overlapping: it starts once the first one is already waiting. */
	Supplier<Answer> afterALockWait(Supplier<Answer> request) {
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

	Long insertNetwork(Long company) {
		return jdbc.queryForObject("INSERT INTO network (company_id, name) VALUES (?, 'Avisos') RETURNING id",
				Long.class, company);
	}

	/** A company that does not sell, with its administrator, so the others can see it. */
	Long insertKiosk(String name, String cuit) {
		Long id = insertCompany(name, cuit);
		jdbc.update("UPDATE company SET type = 'RETAILER', sells_to_companies = false WHERE id = ?", id);
		insertUser(id, cuit + "@prueba.example", "ADMIN");
		return id;
	}

	/** In the network of the company of the test. */
	void insertMember(Long company, String status) {
		jdbc.update("""
				INSERT INTO network_member (network_id, company_id, status, since)
				SELECT id, ?, ?, CASE WHEN ? = 'ACTIVE' THEN now() END FROM network WHERE company_id = ?
				""", company, status, status, companyId);
	}

	/** Company, status, date of the invitation in milliseconds, and whether it has "since". */
	List<String> members() {
		return jdbc.queryForList("""
				SELECT concat_ws('|', company_id, status, (extract(epoch from invited_at) * 1000)::bigint,
				    coalesce(since::text, 'no date')) FROM network_member ORDER BY company_id
				""", String.class);
	}

	long count(String table) {
		return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
	}

	void stopSelling() {
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", companyId);
	}

}
