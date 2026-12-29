package com.stockempresas.product;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

/** The product of the receiver with the same barcode, whatever its name. ProductDirectory shows this same one. */
@Component
class BarcodeStep implements MatchStep {

	private final ProductRepository products;

	BarcodeStep(ProductRepository products) {
		this.products = products;
	}

	/**
	 * One query for all the lines. Nobody read these products before without locking them, so it sees them as they
	 * are once locked.
	 */
	@Override
	public Map<Long, Product> match(Long companyId, List<ReceivedItem> pending) {
		var barcodes = pending.stream().map(ReceivedItem::barcode).filter(Objects::nonNull).toList();
		var found = new HashMap<Long, Product>();
		// An empty "in" still goes to the database.
		if (barcodes.isEmpty()) {
			return found;
		}
		var byBarcode = products.findAllByBarcodeForUpdate(companyId, barcodes).stream()
			.collect(Collectors.toMap(Product::barcode, Function.identity()));
		for (var item : pending) {
			if (byBarcode.containsKey(item.barcode())) {
				found.put(item.lineId(), byBarcode.get(item.barcode()));
			}
		}
		return found;
	}

}
