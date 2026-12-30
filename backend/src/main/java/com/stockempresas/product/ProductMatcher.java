package com.stockempresas.product;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * Finds in which product of the receiver each line of a shipment enters. Each step takes the lines that the
 * ones before could not resolve. A new criterion is a new class and its place in the list.
 */
@Component
class ProductMatcher {

	/** The only place with the order. Creating goes last, because it resolves everything it gets. */
	private final List<MatchStep> steps;

	ProductMatcher(BarcodeStep barcode, CreateProductStep create) {
		this.steps = List.of(barcode, create);
	}

	/** The product of every line, by the id of the line. */
	Map<Long, Product> match(Long companyId, List<ReceivedItem> items) {
		var matched = new HashMap<Long, Product>();
		for (var step : steps) {
			var pending = items.stream().filter(item -> !matched.containsKey(item.lineId())).toList();
			matched.putAll(step.match(companyId, pending));
		}
		return matched;
	}

}
