package com.stockempresas.product;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.stockempresas.account.SignedInUser;

/** What the purchases need to know about the products. It only reads: the stock is changed by StockService. */
@Component
public class PurchaseProducts {

	/** What anyone can see in the catalog. The barcode is null when it has none; the price is always there. */
	public record PublishedProduct(Long id, String name, String barcode, BigDecimal price) {
	}

	/** What a company has of a product, and what of that is not reserved. */
	public record StockLevel(Long productId, int stock, int available) {
	}

	private final PurchaseProductRepository products;

	PurchaseProducts(PurchaseProductRepository products) {
		this.products = products;
	}

	/**
	 * Those of the ids that the company sells today, by id and in one query. The rest are left out without
	 * saying why: not published, of another company, or missing.
	 */
	public List<PublishedProduct> publishedBy(Long companyId, Collection<Long> ids) {
		return products.findPublished(companyId, ids);
	}

	/**
	 * The stock of those of the ids that are of the own company. It takes the person, and not a company, so
	 * no mistake of the caller can show the stock of another one.
	 */
	public Map<Long, StockLevel> stockOf(SignedInUser user, Collection<Long> ids) {
		return products.findStock(user.companyId(), ids)
			.stream()
			.collect(Collectors.toMap(StockLevel::productId, Function.identity()));
	}

}
