package com.stockempresas.product;

import org.springframework.stereotype.Component;

/**
 * What other modules can ask about the notices of a company. It does not check who asks: the company
 * must come from the own data of the caller, never from the screen.
 */
@Component
public class CatalogNews {

	private final CatalogChangeRepository changes;

	CatalogNews(CatalogChangeRepository changes) {
		this.changes = changes;
	}

	/** The id of the last notice of the company, or 0 if it has none. A later one has a greater id. */
	public long lastIdOf(Long companyId) {
		return changes.lastIdOf(companyId);
	}

}
