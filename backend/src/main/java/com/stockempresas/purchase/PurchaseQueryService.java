package com.stockempresas.purchase;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyDirectory;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.account.UserDirectory;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/** What the two companies of a purchase can look at. */
@Service
class PurchaseQueryService {

	private final PurchaseRepository purchases;

	private final PurchaseLineRepository lines;

	private final PurchaseEventRepository events;

	private final CompanyDirectory directory;

	private final UserDirectory people;

	PurchaseQueryService(PurchaseRepository purchases, PurchaseLineRepository lines, PurchaseEventRepository events,
			CompanyDirectory directory, UserDirectory people) {
		this.purchases = purchases;
		this.lines = lines;
		this.events = events;
		this.directory = directory;
		this.people = people;
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	PurchaseDetail find(SignedInUser user, Long id) {
		Purchase purchase = purchases.findVisible(id, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		var asked = lines.findByPurchaseIdOrderById(purchase.id());
		var steps = events.findByPurchaseIdOrderById(purchase.id());
		var companies = directory.summariesOf(List.of(purchase.buyerId(), purchase.supplierId()));
		var users = people.namesOf(steps.stream().map(PurchaseEvent::userId).collect(Collectors.toSet()));
		return new PurchaseDetail(purchase.id(), purchase.sideOf(user.companyId()),
				companies.get(purchase.buyerId()).name(), companies.get(purchase.supplierId()).name(), purchase.supplierId(),
				purchase.status(), null, PurchaseLine.totalOf(asked), purchase.createdAt(), purchase.version(),
				// Answering, changing and cancelling do not exist yet.
				List.of(), asked.stream().map(PurchaseDetail.Line::of).toList(),
				steps.stream().map(event -> PurchaseDetail.Event.of(event, users.get(event.userId()))).toList());
	}

}
