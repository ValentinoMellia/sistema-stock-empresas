package com.stockempresas.shipment;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyDirectory;
import com.stockempresas.account.CompanyService;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.product.StockService;
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.InvalidFieldException;

/** The transactions of the shipments. The stock is changed only by StockService, inside the same transaction. */
@Service
class ShipmentService {

	/** Each wait for a product has its own limit, but many of them add up, and waiting for a key has none. */
	private static final int MAX_SECONDS = 5;

	private final ShipmentRepository shipments;

	private final ShipmentLineRepository lines;

	private final ShipmentEventRepository events;

	private final StockService stock;

	private final CompanyService companies;

	private final CompanyDirectory directory;

	private final Clock clock;

	ShipmentService(ShipmentRepository shipments, ShipmentLineRepository lines, ShipmentEventRepository events,
			StockService stock, CompanyService companies, CompanyDirectory directory, Clock clock) {
		this.shipments = shipments;
		this.lines = lines;
		this.events = events;
		this.stock = stock;
		this.companies = companies;
		this.directory = directory;
		this.clock = clock;
	}

	/**
	 * The order matters. The key goes before the destination and the stock, because both may have
	 * changed since the first time. The shipment is saved with its key before touching the stock, so
	 * the database lets only one of two equal requests go on. The lines go after the stock, because
	 * they copy the products once they are locked.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	ShipmentResponse dispatch(SignedInUser user, IdempotencyKey key, DispatchRequest request) {
		user.requireSelling();
		var repeated = findRepeated(user, key);
		if (repeated.isPresent()) {
			return repeated.get();
		}
		requireValid(user, request);
		// The database keeps microseconds: with more digits, a repeated key would get another date.
		var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		var shipment = shipments.save(new Shipment(user.companyId(), request.destinationId(), key, now));
		shipments.flush();
		var sent = stock.dispatch(user, shipment.id(), request.items())
			.stream()
			.map(item -> lines.save(new ShipmentLine(shipment, item)))
			.toList();
		events.save(new ShipmentEvent(shipment.id(), ShipmentEventType.DISPATCHED, user.id(), now));
		return respond(shipment, sent);
	}

	/** The shipment that already has this key, for the request that lost the race to save it. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Optional<ShipmentResponse> repeated(SignedInUser user, IdempotencyKey key) {
		user.requireSelling();
		return findRepeated(user, key);
	}

	private void requireValid(SignedInUser user, DispatchRequest request) {
		if (request.repeatsAProduct()) {
			throw new InvalidFieldException("lines", "Cada producto puede estar una sola vez");
		}
		if (request.destinationId().equals(user.companyId())) {
			throw new InvalidFieldException("destinationId", "Tiene que ser otra empresa");
		}
		companies.findVisible(request.destinationId());
	}

	private Optional<ShipmentResponse> findRepeated(SignedInUser user, IdempotencyKey key) {
		return shipments.findByOriginIdAndRequestKey(user.companyId(), key.value()).map(shipment -> {
			key.requireSameContent(shipment.requestHash());
			return respond(shipment, lines.findByShipmentIdOrderById(shipment.id()));
		});
	}

	/** The name comes from the directory: a repeated key is answered even if the destination was suspended later. */
	private ShipmentResponse respond(Shipment shipment, List<ShipmentLine> sent) {
		Long destination = shipment.destinationId();
		return ShipmentResponse.of(shipment, directory.summariesOf(List.of(destination)).get(destination).name(), sent);
	}

}
