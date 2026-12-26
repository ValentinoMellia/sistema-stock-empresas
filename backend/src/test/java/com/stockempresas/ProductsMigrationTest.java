package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProductsMigrationTest extends AbstractMigrationTest {

	Long companyId;
	Long userId;
	Long productId;

	@BeforeEach
	void insertProductOfACompany() {
		companyId = insertCompany("20111111112");
		userId = insertUser(companyId, "ana@empresa.example");
		productId = insertProduct(companyId, "GAS");
	}

	@Test
	void rejectsNegativeStock() {
		// reserved_valid would reject it too, but PostgreSQL checks constraints in name order.
		assertRejected("product_stock_check", "UPDATE product SET stock = -1 WHERE id = ?", productId);
	}

	@Test
	void rejectsReservingMoreThanTheStock() {
		assertRejected("reserved_valid", "UPDATE product SET reserved = 11 WHERE id = ?", productId);
	}

	@Test
	void rejectsReservingLessThanZero() {
		assertRejected("reserved_valid", "UPDATE product SET reserved = -1 WHERE id = ?", productId);
	}

	@Test
	void rejectsPublishingWithoutAPrice() {
		assertRejected("published_with_price", "UPDATE product SET published = true WHERE id = ?", productId);
	}

	@Test
	void rejectsEditingAMovement() {
		insertOutbound(UUID.randomUUID());

		assertThatThrownBy(() -> jdbc.update("UPDATE stock_movement SET quantity = -2"))
				.hasMessageContaining("stock_movement is immutable");
	}

	@Test
	void rejectsDeletingAMovement() {
		insertOutbound(UUID.randomUUID());

		assertThatThrownBy(() -> jdbc.update("DELETE FROM stock_movement"))
				.hasMessageContaining("stock_movement is immutable");
	}

	@Test
	void rejectsTheSameOperationKeyTwice() {
		UUID key = UUID.randomUUID();
		insertOutbound(key);

		assertThatThrownBy(() -> insertOutbound(key))
				.hasMessageContaining("stock_movement_key");
	}

	@Test
	void rejectsACorrectionWithoutAReason() {
		assertRejected("correction_with_reason", """
				INSERT INTO stock_movement
				    (product_id, company_id, type, quantity, resulting_stock, request_key, request_hash, user_id)
				VALUES (?, ?, 'CORRECTION', -1, 9, gen_random_uuid(), repeat('a', 64), ?)
				""", productId, companyId, userId);
	}

	private void insertOutbound(UUID key) {
		jdbc.update("""
				INSERT INTO stock_movement
				    (product_id, company_id, type, quantity, resulting_stock, request_key, request_hash, user_id)
				VALUES (?, ?, 'OUTBOUND', -1, 9, ?, repeat('a', 64), ?)
				""", productId, companyId, key, userId);
	}

}
