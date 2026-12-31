package com.stockempresas.product;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * Creates the product, empty, without a price and not published. The receiver completes it later. The code is
 * the next free one of AUTO-0001, AUTO-0002 and so on, so receiving never fails because of a code.
 */
@Component
class CreateProductStep implements MatchStep {

	private final ProductRepository products;

	CreateProductStep(ProductRepository products) {
		this.products = products;
	}

	/**
	 * Always in the order of the barcodes, so two shipments that create the same products wait for each other
	 * and never get stuck. It sends them to the database now: if another shipment created one first, this one
	 * fails here and ShipmentCounting starts it again.
	 */
	@Override
	public Map<Long, Product> match(Long companyId, List<ReceivedItem> pending) {
		var created = new HashMap<Long, Product>();
		if (pending.isEmpty()) {
			return created;
		}
		var taken = new HashSet<>(products.findAutomaticCodes(companyId));
		int number = 1;
		for (var item : pending.stream().sorted(byBarcode()).toList()) {
			while (!taken.add(code(number))) {
				number++;
			}
			created.put(item.lineId(),
					products.save(new Product(companyId, code(number), item.name(), item.barcode(), 0)));
		}
		products.flush();
		return created;
	}

	private Comparator<ReceivedItem> byBarcode() {
		return Comparator.comparing(ReceivedItem::barcode, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(ReceivedItem::lineId);
	}

	private String code(int number) {
		return "AUTO-%04d".formatted(number);
	}

}
