package com.stockempresas;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PurchasesMigrationTest extends AbstractMigrationTest {

	Long supplierId;
	Long buyerId;
	Long productId;
	Long purchaseId;

	@BeforeEach
	void insertPurchase() {
		supplierId = insertCompany("20111111112");
		buyerId = insertCompany("20222222223");
		productId = insertProduct(supplierId, "GAS");
		purchaseId = jdbc.queryForObject("""
				INSERT INTO purchase (buyer_id, supplier_id, status, request_key, request_hash)
				VALUES (?, ?, 'SENT', ?, repeat('a', 64)) RETURNING id
				""", Long.class, buyerId, supplierId, UUID.randomUUID());
	}

	@Test
	void rejectsAcceptingMoreThanRequested() {
		jdbc.update("""
				INSERT INTO purchase_line
				    (purchase_id, supplier_id, product_id, name, unit_price, requested_quantity)
				VALUES (?, ?, ?, 'Gaseosa', 100, 10)
				""", purchaseId, supplierId, productId);

		assertRejected("accepted_valid",
				"UPDATE purchase_line SET accepted_quantity = 11 WHERE purchase_id = ?", purchaseId);
	}

	@Test
	void rejectsDispatchingTheSamePurchaseTwice() {
		jdbc.update(dispatch(), supplierId, buyerId, purchaseId, UUID.randomUUID());

		assertRejected("shipment_purchase_id_key",
				dispatch(), supplierId, buyerId, purchaseId, UUID.randomUUID());
	}

	@Test
	void rejectsALineWithAProductOfAnotherCompany() {
		Long buyerProductId = insertProduct(buyerId, "AJE");

		assertRejected("purchase_line_product_id_supplier_id_fkey", """
				INSERT INTO purchase_line
				    (purchase_id, supplier_id, product_id, name, unit_price, requested_quantity)
				VALUES (?, ?, ?, 'Ajeno', 100, 1)
				""", purchaseId, supplierId, buyerProductId);
	}

	@Test
	void rejectsDispatchingThePurchaseToACompanyThatIsNotTheBuyer() {
		Long otherId = insertCompany("20333333334");

		assertRejected("shipment_purchase_id_origin_id_destination_id_fkey",
				dispatch(), supplierId, otherId, purchaseId, UUID.randomUUID());
	}

	private String dispatch() {
		return """
				INSERT INTO shipment (origin_id, destination_id, purchase_id, status, request_key, request_hash)
				VALUES (?, ?, ?, 'IN_TRANSIT', ?, repeat('b', 64))
				""";
	}

}
