package com.stockempresas.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.AbstractApiTest;

class ProductMatcherTest extends AbstractApiTest {

	private static final String WATER = "2000000000015";

	@Autowired
	private ProductMatcher matcher;

	@Autowired
	private TransactionTemplate transaction;

	// With the steps in another order the water would be created again, and the database refuses it.
	@Test
	void searchesByBarcodeBeforeCreating() {
		jdbc.update("INSERT INTO product (company_id, code, name, barcode, stock) VALUES (?, 'CHICA', 'Agua chica', ?, 4)",
				companyId, WATER);

		var codes = transaction.execute(status -> {
			var matched = matcher.match(companyId, List.of(new ReceivedItem(1L, "Sin código", null, 1),
					new ReceivedItem(2L, "Papas fritas", "2000000000039", 5), new ReceivedItem(3L, "Agua mineral", WATER, 10)));
			return List.of(matched.get(1L).code(), matched.get(2L).code(), matched.get(3L).code());
		});

		assertThat(codes).containsExactly("AUTO-0002", "AUTO-0001", "CHICA");
		// Matching only says where: the stock enters with its movement.
		assertThat(jdbc.queryForList("SELECT concat_ws('|', code, name, stock) FROM product ORDER BY code", String.class))
			.containsExactly("AUTO-0001|Papas fritas|0", "AUTO-0002|Sin código|0", "CHICA|Agua chica|4");
	}

}
