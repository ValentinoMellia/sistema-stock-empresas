package com.stockempresas.purchase;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.stockempresas.shared.IdempotencyKey;

/**
 * What one company asks another for. The lines and the events keep the number of the purchase, and not
 * the other way round, as in a shipment.
 */
@Entity
class Purchase {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "purchase_seq")
	@SequenceGenerator(name = "purchase_seq", sequenceName = "purchase_seq", allocationSize = 50)
	private Long id;

	private Long buyerId;

	private Long supplierId;

	@Enumerated(EnumType.STRING)
	private PurchaseStatus status;

	private UUID requestKey;

	@JdbcTypeCode(SqlTypes.CHAR)
	private String requestHash;

	private Instant createdAt;

	@Version
	private long version;

	protected Purchase() {
	}

	/** Every purchase starts waiting for the answer of the supplier. */
	Purchase(Long buyerId, Long supplierId, IdempotencyKey key, Instant createdAt) {
		this.buyerId = buyerId;
		this.supplierId = supplierId;
		this.status = PurchaseStatus.SENT;
		this.requestKey = key.value();
		this.requestHash = key.hash();
		this.createdAt = createdAt;
	}

	PurchaseSide sideOf(Long companyId) {
		return buyerId.equals(companyId) ? PurchaseSide.BOUGHT : PurchaseSide.SOLD;
	}

	Long otherCompany(Long companyId) {
		return buyerId.equals(companyId) ? supplierId : buyerId;
	}

	void moveTo(PurchaseStatus next) {
		status = next;
	}

	Long id() {
		return id;
	}

	Long buyerId() {
		return buyerId;
	}

	Long supplierId() {
		return supplierId;
	}

	PurchaseStatus status() {
		return status;
	}

	String requestHash() {
		return requestHash;
	}

	Instant createdAt() {
		return createdAt;
	}

	long version() {
		return version;
	}

}
