package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/**
 * Pedro works in the kiosk, which buys and does not sell, and Lucía in the distributor, which publishes
 * sodas and chips. Each test starts with both signed in.
 */
abstract class AbstractPurchaseTest extends AbstractApiTest {

	protected static final String PURCHASES = "/api/v1/purchases";

	protected static final String FULL_STOCK = "SODA|100|20|0,CHIPS|50|0|0";

	protected Long kiosk;

	protected Long pedroId;

	protected Long soda;

	protected Long chips;

	/** The one who buys. The browser of the base class is of Lucía, the one who sells. */
	protected Browser pedro;

	@BeforeEach
	void signInBothCompanies() {
		jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
		kiosk = insertCompany("Kiosco La Esquina", "30999999992");
		jdbc.update("UPDATE company SET type = 'RETAILER', sells_to_companies = false WHERE id = ?", kiosk);
		pedroId = insertUser(kiosk, "pedro@prueba.example", "OPERATOR");
		jdbc.update("UPDATE app_user SET name = 'Pedro Prueba' WHERE id = ?", pedroId);
		pedro = signedIn("pedro@prueba.example");
		soda = insertProduct(companyId, "SODA", "Gaseosa", "2000000000015", 100, "1500.00", true);
		jdbc.update("UPDATE product SET reserved = 20 WHERE id = ?", soda);
		chips = insertProduct(companyId, "CHIPS", "Papas fritas", null, 50, "700.00", true);
	}

	protected Long insertProduct(Long company, String code, String name, String barcode, int stock, String price,
			boolean published) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock, price, published)
				VALUES (?, ?, ?, ?, ?, ?::numeric, ?) RETURNING id
				""", Long.class, company, code, name, barcode, stock, price, published);
	}

	protected void suspend(Long company) {
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", company);
	}

	protected Browser signedIn(String email) {
		var another = new Browser(port);
		assertThat(another.signIn(email, PASSWORD).status()).isEqualTo(200);
		return another;
	}

	@SuppressWarnings("unchecked")
	protected List<Map<String, Object>> list(Map<String, Object> body, String field) {
		return (List<Map<String, Object>>) body.get(field);
	}

	protected void assertRejected(Answer answer, String field) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(list(answer.body(), "errors")).extracting(error -> error.get("field")).isEqualTo(List.of(field));
	}

	protected void assertNotFound(Answer answer) {
		assertThat(answer.error()).isEqualTo("404 NOT_FOUND");
		assertThat(answer.body()).containsEntry("detail", "No lo encontramos.").containsEntry("data", null);
	}

	/** Code, stock, reserved and version of every product, separated by commas. */
	protected void assertProducts(String expected) {
		assertThat(rows("SELECT concat_ws('|', code, stock, reserved, version) FROM product ORDER BY id"))
			.containsExactly(expected.split(","));
	}

	/** Whatever was done, what is reserved is what was accepted in the purchases that did not leave yet. */
	protected void assertReservedIsWhatWasAccepted() {
		assertThat(rows("""
				SELECT concat_ws('|', code, reserved, accepted) FROM (SELECT code, reserved,
				(SELECT coalesce(sum(accepted_quantity), 0) FROM purchase_line JOIN purchase ON purchase.id = purchase_id
				WHERE product_id = product.id AND status IN ('ADJUSTED', 'ACCEPTED')) AS accepted FROM product) AS compared
				WHERE reserved <> accepted""")).isEmpty();
	}

	protected List<String> rows(String sql) {
		return jdbc.queryForList(sql, String.class);
	}

	protected String join(Object... values) {
		return Arrays.stream(values).map(String::valueOf).collect(Collectors.joining("|"));
	}

	/** Such as Map.of, which does not take nulls. */
	protected Map<String, Object> map(Object... pairs) {
		var map = new HashMap<String, Object>();
		for (int index = 0; index < pairs.length; index += 2) {
			map.put((String) pairs[index], pairs[index + 1]);
		}
		return map;
	}

}
