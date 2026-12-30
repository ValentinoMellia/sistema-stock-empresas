package com.stockempresas.purchase;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyDirectory;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.account.UserDirectory;
import com.stockempresas.product.PurchaseProducts;
import com.stockempresas.product.PurchaseProducts.StockLevel;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PageRequestFactory;
import com.stockempresas.shipment.ShipmentDirectory;
import com.stockempresas.shipment.ShipmentDirectory.Located;
import com.stockempresas.shipment.ShipmentDirectory.Step;

/**
 * What the two companies of a purchase can look at. The names and the lines are asked once for the
 * whole page, not once per row.
 */
@Service
class PurchaseQueryService {

	private static final PageRequestFactory PAGES = new PageRequestFactory(Sort.Order.desc("createdAt"));

	private final PurchaseRepository purchases;

	private final PurchaseLineRepository lines;

	private final PurchaseEventRepository events;

	private final CompanyDirectory directory;

	private final UserDirectory people;

	private final PurchaseProducts products;

	private final ShipmentDirectory shipments;

	PurchaseQueryService(PurchaseRepository purchases, PurchaseLineRepository lines, PurchaseEventRepository events,
			CompanyDirectory directory, UserDirectory people, PurchaseProducts products,
			ShipmentDirectory shipments) {
		this.purchases = purchases;
		this.lines = lines;
		this.events = events;
		this.directory = directory;
		this.people = people;
		this.products = products;
		this.shipments = shipments;
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Page<PurchaseSummary> list(SignedInUser user, PurchaseFilter filter, PageQuery page) {
		Long own = user.companyId();
		// An empty text is in every name.
		List<Long> named = filter.q().isEmpty() ? List.of() : directory.idsByName(filter.q());
		Page<Purchase> found = purchases.findAll(PurchaseSpecifications.matching(own, filter, named), PAGES.create(page));
		var names = directory.summariesOf(found.map(purchase -> purchase.otherCompany(own)).toSet());
		var asked = lines.findByPurchaseIdIn(found.map(Purchase::id).toList())
			.stream()
			.collect(Collectors.groupingBy(PurchaseLine::purchaseId));
		var sent = shipments.ofPurchases(found.map(Purchase::id).toList());
		return found.map(purchase -> PurchaseSummary.of(purchase, names.get(purchase.otherCompany(own)).name(),
				sent.containsKey(purchase.id()) ? sent.get(purchase.id()).status() : null,
				PurchaseLine.totalOf(asked.getOrDefault(purchase.id(), List.of()))));
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	PurchaseDetail find(SignedInUser user, Long id) {
		Purchase purchase = purchases.findVisible(id, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		var asked = lines.findByPurchaseIdOrderById(purchase.id());
		var shipment = shipments.ofPurchases(List.of(purchase.id())).get(purchase.id());
		var steps = timeline(purchase, shipment);
		var companies = directory.summariesOf(List.of(purchase.buyerId(), purchase.supplierId()));
		var users = people.namesOf(steps.stream().map(Step::userId).collect(Collectors.toSet()));
		var side = purchase.sideOf(user.companyId());
		// The buyer never sees what the supplier has.
		Map<Long, StockLevel> stock = side == PurchaseSide.SOLD
				? products.stockOf(user, asked.stream().map(PurchaseLine::productId).toList())
				: Map.of();
		// Nothing can be done with a suspended company until it comes back.
		boolean suspended = companies.get(purchase.otherCompany(user.companyId())).suspended();
		return new PurchaseDetail(purchase.id(), side,
				companies.get(purchase.buyerId()).name(), companies.get(purchase.supplierId()).name(), purchase.supplierId(),
				purchase.status(), shipment == null ? null : new PurchaseDetail.Shipment(shipment.id(), shipment.status()),
				PurchaseLine.totalOf(asked), purchase.createdAt(), purchase.version(),
				suspended ? List.of() : purchase.status().state().actionsFor(side, user.sellsToCompanies()),
				asked.stream().map(line -> PurchaseDetail.Line.of(line, stock.get(line.productId()))).toList(),
				steps.stream().map(step -> PurchaseDetail.Event.of(step, users.get(step.userId()))).toList());
	}

	/**
	 * What happened to the purchase and then to its shipment. That is the order of time, because nothing happens to a
	 * purchase once it leaves. Both keep the dispatch, and only the one of the shipment is shown.
	 */
	private List<Step> timeline(Purchase purchase, Located shipment) {
		var agreed = events.findByPurchaseIdOrderById(purchase.id())
			.stream()
			.filter(event -> event.type() != PurchaseEventType.DISPATCHED)
			.map(event -> new Step(event.id(), event.type().name(), event.userId(), event.reason(), event.createdAt()));
		var travelled = shipment == null ? Stream.<Step>empty() : shipments.stepsOf(shipment.id()).stream();
		return Stream.concat(agreed, travelled).toList();
	}

}
