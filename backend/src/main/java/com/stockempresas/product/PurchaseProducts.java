package com.stockempresas.product;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

/** What the purchases need to know about the products. It only reads: the stock is changed by StockService. */
@Component
public class PurchaseProducts {

	/** What anyone can see in the catalog. The barcode is null when it has none; the price is always there. */
	public record PublishedProduct(Long id, String name, String barcode, BigDecimal price) {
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

}
