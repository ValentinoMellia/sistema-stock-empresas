package com.stockempresas.shipment;

import java.util.List;
import java.util.regex.Pattern;

import org.springframework.data.jpa.domain.Specification;

/** The conditions of the shipment list, one method each. */
final class ShipmentSpecifications {

	/** Up to 18 digits: a longer number does not fit in an id. */
	private static final Pattern NUMBER = Pattern.compile("\\d{1,18}");

	private ShipmentSpecifications() {
	}

	/**
	 * The company is not one of the filters: it is always there. The ids are those of the companies
	 * whose name has the searched text.
	 */
	static Specification<Shipment> matching(Long companyId, ShipmentFilter filter, List<Long> named) {
		return ofCompany(companyId).and(onSide(companyId, filter.side()))
			.and(withStatus(filter.status()))
			.and(found(companyId, filter.q(), named));
	}

	/** Sent or received by the company. */
	private static Specification<Shipment> ofCompany(Long companyId) {
		return (shipment, query, builder) -> builder.or(builder.equal(shipment.get("originId"), companyId),
				builder.equal(shipment.get("destinationId"), companyId));
	}

	private static Specification<Shipment> onSide(Long companyId, ShipmentSide side) {
		if (side == null) {
			return Specification.unrestricted();
		}
		String column = side == ShipmentSide.SENT ? "originId" : "destinationId";
		return (shipment, query, builder) -> builder.equal(shipment.get(column), companyId);
	}

	private static Specification<Shipment> withStatus(ShipmentStatus status) {
		if (status == null) {
			return Specification.unrestricted();
		}
		return (shipment, query, builder) -> builder.equal(shipment.get("status"), status);
	}

	/** By the name of the other company, never of the own one, or by the exact number of the shipment. */
	private static Specification<Shipment> found(Long companyId, String text, List<Long> named) {
		if (text.isEmpty()) {
			return Specification.unrestricted();
		}
		return (shipment, query, builder) -> {
			var sentToThem = builder.and(builder.equal(shipment.get("originId"), companyId),
					shipment.get("destinationId").in(named));
			var sentByThem = builder.and(builder.equal(shipment.get("destinationId"), companyId),
					shipment.get("originId").in(named));
			var byName = builder.or(sentToThem, sentByThem);
			return NUMBER.matcher(text).matches()
					? builder.or(byName, builder.equal(shipment.get("id"), Long.parseLong(text)))
					: byName;
		};
	}

}
