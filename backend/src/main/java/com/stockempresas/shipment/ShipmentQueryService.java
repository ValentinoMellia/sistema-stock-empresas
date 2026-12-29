package com.stockempresas.shipment;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyDirectory;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.account.UserDirectory;
import com.stockempresas.product.ProductDirectory;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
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

	private final ShipmentEventRepository events;

	private final CompanyDirectory directory;

	private final UserDirectory people;

	private final ProductDirectory products;

	ShipmentQueryService(ShipmentRepository shipments, ShipmentLineRepository lines, ShipmentEventRepository events,
			CompanyDirectory directory, UserDirectory people, ProductDirectory products) {
		this.shipments = shipments;
		this.lines = lines;
		this.events = events;
		this.directory = directory;
		this.people = people;
		this.products = products;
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

	/** The delivery note is printed with this: it reads the copies of the lines, never the products of today. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	ShipmentDetail find(SignedInUser user, Long id) {
		Shipment shipment = shipments.findVisible(id, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		var side = shipment.originId().equals(user.companyId()) ? ShipmentSide.SENT : ShipmentSide.RECEIVED;
		var sent = lines.findByShipmentIdOrderById(shipment.id());
		var steps = events.findByShipmentIdOrderById(shipment.id());
		var companies = directory.summariesOf(List.of(shipment.originId(), shipment.destinationId()));
		var users = people.namesOf(steps.stream().map(ShipmentEvent::userId).collect(Collectors.toSet()));
		Map<String, String> ownNames = side == ShipmentSide.RECEIVED
				? products.namesByBarcode(shipment.destinationId(), sent.stream().map(ShipmentLine::barcode).toList())
				: Map.of();
		return new ShipmentDetail(shipment.id(), side, companies.get(shipment.originId()).name(),
				companies.get(shipment.destinationId()).name(), shipment.status(), null, ShipmentResponse.totalOf(sent),
				shipment.createdAt(), shipment.version(),
				// Counting, rejecting and resolving do not exist yet.
				List.of(),
				sent.stream()
					// An empty Map.of does not take a null key.
					.map(line -> ShipmentDetail.Line.of(line,
							line.barcode() == null ? null : ownNames.get(line.barcode())))
					.toList(),
				steps.stream().map(event -> ShipmentDetail.Event.of(event, users.get(event.userId()))).toList());
	}

	private Long otherCompany(SignedInUser user, Shipment shipment) {
		return shipment.originId().equals(user.companyId()) ? shipment.destinationId() : shipment.originId();
	}

}
