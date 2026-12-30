package com.stockempresas.shipment;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyDirectory;
import com.stockempresas.account.CompanyService;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.product.DispatchItem;
import com.stockempresas.product.DispatchedItem;
import com.stockempresas.product.ReceivedItem;
import com.stockempresas.product.StockService;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.InvalidFieldException;
import com.stockempresas.shared.ReasonRequest;

/** The transactions of the shipments. The stock is changed only by StockService, inside the same transaction. */
@Service
public class ShipmentService {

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

	/** The order matters: the key goes before the destination and the stock, because both may have changed since. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	ShipmentResponse dispatch(SignedInUser user, IdempotencyKey key, DispatchRequest request) {
		companies.requireSelling(user);
		var repeated = findRepeated(user, key);
		if (repeated.isPresent()) {
			return repeated.get();
		}
		requireValid(user, request);
		return create(user, request.destinationId(), null, key, id -> stock.dispatch(user, id, request.items()));
	}

	/**
	 * Sends what was already reserved for a purchase, with its prices. Who calls has the purchase locked, and checked
	 * who sends it and its key. It joins that transaction: alone, the purchase would not know that it left.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(propagation = Propagation.MANDATORY)
	public ShipmentResponse dispatchReserved(SignedInUser user, IdempotencyKey key, ReservedGoods goods) {
		var items = goods.lines().stream().map(line -> new DispatchItem(line.productId(), line.quantity())).toList();
		var prices = goods.lines()
			.stream()
			.collect(Collectors.toMap(ReservedGoods.Line::productId, ReservedGoods.Line::unitPrice));
		return create(user, goods.destinationId(), goods.purchaseId(), key,
				id -> stock.dispatchReserved(user, id, items)
					.stream()
					.map(item -> item.withPrice(prices.get(item.productId())))
					.toList());
	}

	/**
	 * The shipment is saved with its key before touching the stock, so the database lets only one of two equal
	 * requests go on. The lines go after the stock, because they copy the products once they are locked.
	 */
	private ShipmentResponse create(SignedInUser user, Long destinationId, Long purchaseId, IdempotencyKey key,
			Function<Long, List<DispatchedItem>> discount) {
		// The database keeps microseconds: with more digits, a repeated key would get another date.
		var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		var shipment = shipments.save(new Shipment(user.companyId(), destinationId, purchaseId, key, now));
		shipments.flush();
		var sent = discount.apply(shipment.id())
			.stream()
			.map(item -> lines.save(new ShipmentLine(shipment, item)))
			.toList();
		events.save(new ShipmentEvent(shipment.id(), ShipmentEventType.DISPATCHED, user.id(), now));
		return respond(shipment, sent);
	}

	/** The shipment that already has this key. A company has only one use for each, with or without a purchase. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	public Optional<ShipmentResponse> repeated(SignedInUser user, IdempotencyKey key) {
		user.requireSelling();
		return findRepeated(user, key);
	}

	/**
	 * What the receiver counted. If it matches, the units enter in its stock. If not, only the count is saved:
	 * the units wait for the sender to answer.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void count(SignedInUser user, Long id, CountRequest request) {
		var shipment = lockFor(ShipmentAction.COUNT, user, id, request.version());
		var sent = lines.findByShipmentIdOrderById(shipment.id());
		var counted = request.countOf(sent);
		sent.forEach(line -> line.count(counted.get(line.id()).quantity(), counted.get(line.id()).reason()));
		boolean matches = sent.stream().allMatch(line -> line.differenceReason() == null);
		if (matches) {
			var entered = stock.receive(user, shipment.destinationId(), shipment.id(), arrived(sent));
			sent.forEach(line -> line.enterIn(entered.get(line.id())));
		}
		shipment.moveTo(shipment.status().state().afterCount(matches));
		events.save(new ShipmentEvent(shipment.id(),
				matches ? ShipmentEventType.RECEIVED : ShipmentEventType.COUNTED_WITH_DIFFERENCES, user.id(), clock.instant(),
				sent.stream()
					.map(line -> new ShipmentCount(line.id(), shipment.id(), line.receivedQuantity(), line.differenceReason()))
					.toList()));
	}

	/**
	 * The receiver does not take the goods, and the sender gets back all that it sent. An earlier count does not
	 * matter: the sender did not accept it.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void reject(SignedInUser user, Long id, ReasonRequest request) {
		var shipment = lockFor(ShipmentAction.REJECT, user, id, request.version());
		var sent = lines.findByShipmentIdOrderById(shipment.id())
			.stream()
			.map(line -> new DispatchItem(line.originProductId(), line.sentQuantity()))
			.toList();
		stock.giveBack(user, shipment.originId(), shipment.id(), sent);
		shipment.moveTo(shipment.status().state().afterReject());
		events.save(new ShipmentEvent(shipment.id(), ShipmentEventType.REJECTED, user.id(), request.reason(),
				clock.instant()));
	}

	/**
	 * The sender agrees with the count: what arrived enters in the receiver and the rest comes back, or nothing
	 * moves. A line where nothing arrived enters in no product, and a complete one has nothing to give back.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void acceptDifference(SignedInUser user, Long id, AcceptDifferenceRequest request) {
		var shipment = lockFor(ShipmentAction.ACCEPT_DIFFERENCE, user, id, request.version());
		var sent = lines.findByShipmentIdOrderById(shipment.id());
		var missing = sent.stream()
			.filter(line -> line.missingQuantity() > 0)
			.map(line -> new DispatchItem(line.originProductId(), line.missingQuantity()))
			.toList();
		var entered = stock.split(user, shipment.originId(), shipment.destinationId(), shipment.id(), arrived(sent),
				missing);
		sent.forEach(line -> line.enterIn(entered.get(line.id())));
		shipment.moveTo(shipment.status().state().afterAcceptDifference());
		events.save(new ShipmentEvent(shipment.id(), ShipmentEventType.DIFFERENCE_ACCEPTED, user.id(), clock.instant()));
	}

	private List<ReceivedItem> arrived(List<ShipmentLine> counted) {
		return counted.stream()
			.filter(line -> line.receivedQuantity() > 0)
			.map(line -> new ReceivedItem(line.id(), line.name(), line.barcode(), line.receivedQuantity()))
			.toList();
	}

	/**
	 * The sender does not agree with the count, so the receiver counts again. No stock moves, and the count that
	 * was refused stays with its event.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void rejectDifference(SignedInUser user, Long id, ReasonRequest request) {
		var shipment = lockFor(ShipmentAction.REJECT_DIFFERENCE, user, id, request.version());
		shipment.moveTo(shipment.status().state().afterRejectDifference());
		events.save(new ShipmentEvent(shipment.id(), ShipmentEventType.DIFFERENCE_REJECTED, user.id(), request.reason(),
				clock.instant()));
	}

	/**
	 * The shipment, once nobody else is changing it and this person can do the action. The order matters: who
	 * is not part of it learns nothing, and only who can do the action learns that the other is suspended.
	 */
	private Shipment lockFor(ShipmentAction action, SignedInUser user, Long id, long seenVersion) {
		var shipment = shipments.findVisibleForUpdate(id, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		if (shipment.sideOf(user.companyId()) != action.side()) {
			throw new BusinessException(ErrorCode.NOT_ALLOWED);
		}
		Long other = shipment.otherCompany(user.companyId());
		if (directory.summariesOf(List.of(other)).get(other).suspended()) {
			throw new BusinessException(ErrorCode.OTHER_COMPANY_SUSPENDED);
		}
		if (shipment.version() != seenVersion) {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}
		shipment.status().state().require(action);
		return shipment;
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
