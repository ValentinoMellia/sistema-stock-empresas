package com.stockempresas.product;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.product.ProductRepository.NameRow;

/**
 * The names of the products of a company, for the modules that only keep their barcodes. It is not
 * an API operation and does not check who asks: the company must come from the own data of the
 * caller, such as a shipment that the person can see. Never pass a company sent by the screen.
 */
@Component
public class ProductDirectory {

	private final ProductRepository products;

	ProductDirectory(ProductRepository products) {
		this.products = products;
	}

	/** The name of each barcode that the company has. Nulls are ignored. One query, or none without codes. */
	@Transactional(readOnly = true)
	public Map<String, String> namesByBarcode(Long companyId, Collection<String> barcodes) {
		var codes = barcodes.stream().filter(Objects::nonNull).toList();
		// An empty "in" still goes to the database.
		if (codes.isEmpty()) {
			return Map.of();
		}
		return products.findNames(companyId, codes).stream()
			.collect(Collectors.toMap(NameRow::getBarcode, NameRow::getName));
	}

}
