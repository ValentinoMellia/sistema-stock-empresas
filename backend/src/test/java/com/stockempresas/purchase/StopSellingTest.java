package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.Browser.Answer;

/** Lucía, now an administrator, wants the distributor to stop selling to other companies. */
class StopSellingTest extends AbstractPurchaseTest {

	private static final String SETTINGS = "/api/v1/company/settings";

	@Autowired
	private TransactionTemplate transaction;

	@BeforeEach
	void makeLuciaAnAdministrator() {
		jdbc.update("UPDATE app_user SET role = 'ADMIN' WHERE id = ?", userId);
	}

	@ParameterizedTest
	@ValueSource(strings = { "SENT", "ADJUSTED", "ACCEPTED", "ON_HOLD" })
	void keepsSellingWhileAPurchaseIsOpen(String status) {
		insertPurchase(kiosk, companyId, status);
		insertPurchase(kiosk, companyId, "DISPATCHED");

		var answer = sells(false);

		assertThat(answer.error()).isEqualTo("409 OPEN_PURCHASES");
		assertThat(answer.body()).containsEntry("data", null).containsEntry("detail",
				"Tenés pedidos sin terminar. Respondelos o cancelalos antes de dejar de vender.");
		assertSells(true);
	}

	@ParameterizedTest
	@ValueSource(strings = { "DISPATCHED", "REJECTED", "CANCELLED" })
	void stopsSellingWhenEveryPurchaseEnded(String status) {
		insertPurchase(kiosk, companyId, status);

		assertThat(sells(false).status()).isEqualTo(200);

		assertSells(false);
	}

	@Test
	void ignoresWhatTheCompanyBuysAndWhatOthersSell() {
		Long factory = insertCompany("Fábrica de prueba", "30999999993");
		insertPurchase(companyId, factory, "SENT");
		insertPurchase(kiosk, factory, "ACCEPTED");

		assertThat(sells(false).status()).isEqualTo(200);

		assertSells(false);
	}

	// Nobody can read the purchases meanwhile, so an answer means that they were not needed.
	@Test
	void doesNotLookAtThePurchasesWhenItGoesOnSelling() {
		insertPurchase(kiosk, companyId, "SENT");

		transaction.executeWithoutResult(status -> {
			jdbc.execute("LOCK TABLE purchase IN ACCESS EXCLUSIVE MODE");
			assertThat(settings("MANUFACTURER", true, true).status()).isEqualTo(200);
		});

		assertThat(rows("SELECT concat_ws('|', type, sells_to_companies, delivers) FROM company WHERE id = " + companyId))
			.containsExactly("MANUFACTURER|t|t");
	}

	@Test
	void hidesTheCatalogUntilItSellsAgain() {
		assertThat(catalog()).containsExactly("Gaseosa", "Papas fritas");

		assertThat(sells(false).status()).isEqualTo(200);
		assertThat(catalog()).isEmpty();
		assertThat(rows("SELECT concat_ws('|', code, published) FROM product ORDER BY id")).containsExactly("SODA|t",
				"CHIPS|t");

		assertThat(sells(true).status()).isEqualTo(200);
		assertThat(catalog()).containsExactly("Gaseosa", "Papas fritas");
	}

	// Modifying does not lock the company: the purchase is open before and after, so the company goes on selling.
	@Test
	void keepsSellingWhileAPurchaseIsBeingModified() {
		Long purchase = ((Number) send().body().get("id")).longValue();
		jdbc.update("UPDATE purchase SET status = 'ON_HOLD' WHERE id = ?", purchase);

		var modified = transaction.execute(status -> {
			jdbc.execute("LOCK TABLE purchase_line IN EXCLUSIVE MODE");
			var running = CompletableFuture.supplyAsync(() -> pedro.send("PUT", PURCHASES + "/" + purchase + "/lines",
					"{\"version\":0,\"lines\":[{\"productId\":" + soda + ",\"quantity\":3,\"seenPrice\":1500}]}"));
			waitUntilBlocked(1);
			assertThat(sells(false).error()).isEqualTo("409 OPEN_PURCHASES");
			return running;
		});

		assertThat(modified.join().status()).isEqualTo(200);
		assertThat(rows("SELECT status FROM purchase")).containsExactly("SENT");
		assertSells(true);
	}

	private Answer sells(boolean sells) {
		return settings("DISTRIBUTOR", sells, false);
	}

	private Answer settings(String type, boolean sells, boolean delivers) {
		return browser.send("PUT", SETTINGS,
				"{\"type\":\"%s\",\"sellsToCompanies\":%s,\"delivers\":%s}".formatted(type, sells, delivers));
	}

	/** Pedro asks the distributor for two sodas. */
	private Answer send() {
		return pedro.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", PURCHASES, "{\"supplierId\":"
				+ companyId + ",\"lines\":[{\"productId\":" + soda + ",\"quantity\":2,\"seenPrice\":1500}]}");
	}

	private List<Object> catalog() {
		var answer = pedro.get("/api/v1/companies/" + companyId + "/catalog");
		assertThat(answer.status()).isEqualTo(200);
		return list(answer.body(), "content").stream().map(product -> product.get("name")).toList();
	}

	private void insertPurchase(Long buyer, Long supplier, String status) {
		jdbc.update("""
				INSERT INTO purchase (buyer_id, supplier_id, status, request_key, request_hash)
				VALUES (?, ?, ?, gen_random_uuid(), repeat('0', 64))
				""", buyer, supplier, status);
	}

	private void assertSells(boolean expected) {
		assertThat(jdbc.queryForObject("SELECT sells_to_companies FROM company WHERE id = ?", Boolean.class, companyId))
			.isEqualTo(expected);
	}

}
