package com.stockempresas.activity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

/**
 * The query that joins the four histories. It is SQL because JPA cannot express a union of different tables, and
 * the text is fixed: what comes from outside goes only in parameters.
 *
 * <p>Each part filters by the company and the dates on its own. Movements and price changes have an index by
 * company and date. Shipment and purchase events do not: without a person, they are reached through the
 * shipments and purchases of the company, and the dates only discard rows.
 *
 * <p>The type turns a whole part off. Shipments and purchases belong to both companies; movements and price
 * changes, to the company of the product. The dispatch of a purchase is left out: the shipment keeps it too.
 *
 * <p>The name of who did it leaves the database only when they are of the company; otherwise, the name of
 * their company does.
 */
@Repository
class ActivityHistory {

	private static final String LISTED = """
			SELECT h.type, h.id, h.action, h.target_id, h.product, h.quantity, h.old_price, h.new_price, h.reason,
				h.created_at,
				CASE WHEN u.company_id = :company THEN u.name END AS user_name,
				CASE WHEN u.company_id <> :company THEN c.name END AS other_company
			FROM (
				SELECT 'SHIPMENT' AS type, e.id, e.type AS action, e.shipment_id AS target_id,
					CAST(NULL AS varchar) AS product, CAST(NULL AS int) AS quantity,
					CAST(NULL AS numeric) AS old_price, CAST(NULL AS numeric) AS new_price, e.reason, e.created_at,
					e.user_id
				FROM shipment s JOIN shipment_event e ON e.shipment_id = s.id
				WHERE (s.origin_id = :company OR s.destination_id = :company) AND :shipments
					AND e.created_at BETWEEN :from AND :to AND (:anyUser OR e.user_id = :userId)
				UNION ALL
				SELECT 'PURCHASE', e.id, e.type, e.purchase_id, NULL, NULL, NULL, NULL, e.reason, e.created_at, e.user_id
				FROM purchase p JOIN purchase_event e ON e.purchase_id = p.id
				WHERE (p.buyer_id = :company OR p.supplier_id = :company) AND e.type <> 'DISPATCHED' AND :purchases
					AND e.created_at BETWEEN :from AND :to AND (:anyUser OR e.user_id = :userId)
				UNION ALL
				SELECT 'MOVEMENT', m.id, m.type, m.product_id, p.name, m.quantity, NULL, NULL, m.reason, m.created_at,
					m.user_id
				FROM stock_movement m JOIN product p ON p.id = m.product_id
				WHERE m.company_id = :company AND :movements
					AND m.created_at BETWEEN :from AND :to AND (:anyUser OR m.user_id = :userId)
				UNION ALL
				SELECT 'PRICE', g.id, g.type, g.product_id, g.name, NULL, g.old_price, g.new_price, NULL, g.created_at,
					g.user_id
				FROM catalog_change g
				WHERE g.company_id = :company AND g.type = 'PRICE' AND :prices
					AND g.created_at BETWEEN :from AND :to AND (:anyUser OR g.user_id = :userId)
			) AS h
			JOIN app_user u ON u.id = h.user_id
			JOIN company c ON c.id = u.company_id
			-- A person of another company gives an empty list, as one who does not exist.
			WHERE (:anyUser OR u.company_id = :company)
			""";

	/** The id repeats between the histories, so the type goes before it: no row can change page. */
	private static final String NEWEST_FIRST = "ORDER BY h.created_at DESC, h.type, h.id DESC";

	private final EntityManager entityManager;

	ActivityHistory(EntityManager entityManager) {
		this.entityManager = entityManager;
	}

	/** One query for the page and one for the total, however many rows there are. */
	@SuppressWarnings("unchecked")
	Page<ActivityResponse> find(Long companyId, ActivityFilter filter, PageRequest page) {
		Query rows = entityManager.createNativeQuery(LISTED + NEWEST_FIRST, Tuple.class)
			.setFirstResult((int) page.getOffset())
			.setMaxResults(page.getPageSize());
		Query total = entityManager.createNativeQuery("SELECT count(*) FROM (" + LISTED + ") AS listed", Long.class);
		List<Tuple> found = filtered(rows, companyId, filter).getResultList();
		return new PageImpl<>(found.stream().map(ActivityHistory::response).toList(), page,
				(Long) filtered(total, companyId, filter).getSingleResult());
	}

	/** Never a null parameter: PostgreSQL could not tell its type. Without a person, the id is not looked at. */
	private Query filtered(Query query, Long companyId, ActivityFilter filter) {
		ActivityType type = filter.type();
		return query.setParameter("company", companyId)
			.setParameter("from", filter.from())
			.setParameter("to", filter.to())
			.setParameter("anyUser", filter.userId() == null)
			.setParameter("userId", filter.userId() == null ? 0L : filter.userId())
			.setParameter("shipments", type == null || type == ActivityType.SHIPMENT)
			.setParameter("purchases", type == null || type == ActivityType.PURCHASE)
			.setParameter("movements", type == null || type == ActivityType.MOVEMENT)
			.setParameter("prices", type == null || type == ActivityType.PRICE);
	}

	private static ActivityResponse response(Tuple row) {
		return new ActivityResponse(row.get("id", Long.class), ActivityType.valueOf(row.get("type", String.class)),
				row.get("action", String.class), row.get("user_name", String.class),
				row.get("other_company", String.class), row.get("target_id", Long.class),
				row.get("product", String.class), row.get("quantity", Integer.class),
				row.get("old_price", BigDecimal.class), row.get("new_price", BigDecimal.class),
				row.get("reason", String.class), row.get("created_at", Instant.class));
	}

}
