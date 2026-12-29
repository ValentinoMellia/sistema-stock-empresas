package com.stockempresas.product;

import java.time.Clock;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Saves the notice of each change, before the transaction that made the change is confirmed. */
@Component
class CatalogChangeListener {

	private final CatalogChangeRepository changes;

	private final Clock clock;

	CatalogChangeListener(CatalogChangeRepository changes, Clock clock) {
		this.changes = changes;
		this.clock = clock;
	}

	@EventListener
	void save(CatalogChanged change) {
		changes.save(new CatalogChange(change, clock.instant()));
	}

}
