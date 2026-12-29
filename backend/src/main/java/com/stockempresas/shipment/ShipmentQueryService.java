package com.stockempresas.shipment;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyDirectory;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PageRequestFactory;

/**
 * What the two companies of a shipment can look at. Seeing does not ask to sell. The names and the
 * lines are asked once for the whole page, not once per row.
 */
@Service
class ShipmentQueryService {

	private static final PageRequestFactory PAGES = new PageRequestFactory(Sort.Order.desc("createdAt"));

	private final ShipmentRepository shipments;

	private final ShipmentLineRepository lines;

	private final CompanyDirectory directory;

	ShipmentQueryService(ShipmentRepository shipments, ShipmentLineRepository lines, CompanyDirectory directory) {
		this.shipments = shipments;
		this.lines = lines;
		this.directory = directory;
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Page<ShipmentSummary> list(SignedInUser user, ShipmentFilter filter, PageQuery page) {
		// An empty text is in every name.
		List<Long> named = filter.q().isEmpty() ? List.of() : directory.idsByName(filter.q());
		Page<Shipment> found = shipments.findAll(ShipmentSpecifications.matching(user.companyId(), filter, named),
				PAGES.create(page));
		var names = directory.summariesOf(found.map(shipment -> otherCompany(user, shipment)).toSet());
		var sent = lines.findByShipmentIdInOrderById(found.map(Shipment::id).toList())
			.stream()
			.collect(Collectors.groupingBy(ShipmentLine::shipmentId));
		return found.map(shipment -> ShipmentSummary.of(shipment, names.get(otherCompany(user, shipment)).name(),
				ShipmentResponse.totalOf(sent.getOrDefault(shipment.id(), List.of()))));
	}

	private Long otherCompany(SignedInUser user, Shipment shipment) {
		return shipment.originId().equals(user.companyId()) ? shipment.destinationId() : shipment.originId();
	}

}
