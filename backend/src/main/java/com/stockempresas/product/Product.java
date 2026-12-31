package com.stockempresas.product;

import java.math.BigDecimal;
import java.util.Map;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Version;

import org.hibernate.annotations.OptimisticLock;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.InvalidFieldException;

/**
 * What a company sells or keeps, with its own code and name. The version protects what people
 * edit: a sale changes the stock without making an open edition fail.
 */
@Entity
class Product {

	/** Far from the largest number the column can hold. */
	private static final int MAX_STOCK = 1_000_000_000;

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "product_seq")
	@SequenceGenerator(name = "product_seq", sequenceName = "product_seq", allocationSize = 50)
	private Long id;

	private Long companyId;

	private String code;

	private String name;

	/** Null when it has none. */
	private String barcode;

	@OptimisticLock(excluded = true)
	private int stock;

	@OptimisticLock(excluded = true)
	private int reserved;

	/** Null until someone sets it. */
	private BigDecimal price;

	private boolean published;

	@Version
	private long version;

	protected Product() {
	}

	Product(Long companyId, String code, String name, String barcode, int initialStock) {
		this.companyId = companyId;
		this.code = code;
		this.name = name;
		this.barcode = barcode;
		this.stock = initialStock;
	}

	/** Only what people write. The stock changes with a movement. */
	void edit(String code, String name, String barcode) {
		this.code = code;
		this.name = name;
		this.barcode = barcode;
	}

	/**
	 * The price must be valid already. It is kept with two decimals, as the database does. Returns
	 * false if it was the same: 1500 and 1500.00 are one price.
	 */
	boolean changePrice(BigDecimal newPrice) {
		BigDecimal twoDecimals = newPrice.setScale(2);
		if (twoDecimals.equals(price)) {
			return false;
		}
		price = twoDecimals;
		return true;
	}

	/** Returns false if it was already like that. */
	boolean changePublication(boolean publish) {
		if (publish == published) {
			return false;
		}
		if (publish && price == null) {
			throw new BusinessException(ErrorCode.PRICE_REQUIRED);
		}
		published = publish;
		return true;
	}

	boolean canReceive(int quantity) {
		return quantity <= MAX_STOCK - stock;
	}

	void receive(int quantity) {
		if (!canReceive(quantity)) {
			throw new InvalidFieldException("quantity", "El stock puede llegar hasta 1.000.000.000");
		}
		stock += quantity;
	}

	void sell(int quantity) {
		if (quantity > available()) {
			throw new BusinessException(ErrorCode.NOT_ENOUGH_STOCK, ErrorCode.NOT_ENOUGH_STOCK.detail(),
					StockShortage.of(this, quantity));
		}
		stock -= quantity;
	}

	/**
	 * Takes out units that were kept apart, from the stock and from what is reserved in one step: they are never
	 * available in between. More than the reserved is a mistake of ours.
	 */
	void sellReserved(int quantity) {
		release(quantity);
		stock -= quantity;
	}

	/** Keeps units apart for a purchase: they are still here, and nobody else can take them. */
	void reserve(int quantity) {
		if (quantity > available()) {
			throw new BusinessException(ErrorCode.NOT_ENOUGH_STOCK, ErrorCode.NOT_ENOUGH_STOCK.detail(),
					StockShortage.of(this, quantity));
		}
		reserved += quantity;
	}

	/** Gives back units that were kept apart: anyone can take them again. More than the reserved is a mistake of ours. */
	void release(int quantity) {
		if (quantity > reserved) {
			throw new IllegalStateException("Product " + id + " has less reserved than what is taken");
		}
		reserved -= quantity;
	}

	/** What a person counted takes the place of the stock. Returns the difference, negative if units were missing. */
	int correctTo(int newStock) {
		if (newStock < reserved) {
			throw new BusinessException(ErrorCode.BELOW_RESERVED, ErrorCode.BELOW_RESERVED.detail(),
					Map.of("reserved", reserved));
		}
		if (newStock == stock) {
			throw new InvalidFieldException("newStock", "Tiene que ser distinto del stock actual");
		}
		int difference = newStock - stock;
		stock = newStock;
		return difference;
	}

	/** What can still be sold: the reserved units belong to accepted purchases. */
	int available() {
		return stock - reserved;
	}

	Long id() {
		return id;
	}

	Long companyId() {
		return companyId;
	}

	String code() {
		return code;
	}

	String name() {
		return name;
	}

	String barcode() {
		return barcode;
	}

	int stock() {
		return stock;
	}

	int reserved() {
		return reserved;
	}

	BigDecimal price() {
		return price;
	}

	boolean published() {
		return published;
	}

	long version() {
		return version;
	}

}
