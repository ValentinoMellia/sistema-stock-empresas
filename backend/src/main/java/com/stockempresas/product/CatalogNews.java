package com.stockempresas.product;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

/**
 * What other modules can ask about the notices of a company. It does not check who asks: the company
 * must come from the own data of the caller, never from the screen.
 */
@Component
public class CatalogNews {

	/** What another company is told: never the stock, the internal code or who made the change. */
	public record Notice(Long id, Long companyId, String type, String product, BigDecimal oldPrice, BigDecimal newPrice,
			Instant createdAt) {
	}

	private final CatalogChangeRepository changes;

	CatalogNews(CatalogChangeRepository changes) {
		this.changes = changes;
	}

	/** A page of what these companies tell the others, newest first. */
	public Page<Notice> visibleOf(Collection<Long> companyIds, Pageable pageable) {
		// An empty "in" still goes to the database.
		if (companyIds.isEmpty()) {
			return Page.empty(pageable);
		}
		return changes.findByCompanyIdInAndVisibleTrueOrderByIdDesc(companyIds, pageable)
			.map(change -> new Notice(change.id(), change.companyId(), change.type().name(), change.name(),
					change.oldPrice(), change.newPrice(), change.createdAt()));
	}

	/**
	 * The id of the last notice of the company, or 0 if it has none. A later one has a greater id,
	 * except when two price changes are confirmed in the other order right when the question is made.
	 */
	public long lastIdOf(Long companyId) {
		return changes.lastIdOf(companyId);
	}

	/** The id of the last notice of any company, or 0 if there is none. */
	public long lastId() {
		return changes.lastId();
	}

}
