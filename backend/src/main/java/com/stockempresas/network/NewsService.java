package com.stockempresas.network;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyDirectory;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.network.NetworkMemberRepository.SeenRow;
import com.stockempresas.product.CatalogNews;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.PageQuery;

/**
 * The notices of the networks where the company of the session is a member. A notice is new while its
 * id is greater than the last one seen in its network. The id is taken before confirming: of two price
 * changes at once, one can show up later without being marked as new. It is accepted: it is still listed.
 */
@Service
class NewsService {

	private final NetworkRepository networks;

	private final NetworkMemberRepository members;

	private final CompanyDirectory directory;

	private final CatalogNews news;

	NewsService(NetworkRepository networks, NetworkMemberRepository members, CompanyDirectory directory,
			CatalogNews news) {
		this.networks = networks;
		this.members = members;
		this.directory = directory;
		this.news = news;
	}

	/** A company that shows its notices, and the last one of them that was seen. */
	private record Supplier(Long networkId, String name, long lastSeenId) {
	}

	/** It has only one order. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Page<NewsResponse> list(SignedInUser user, Long networkId, PageQuery page) {
		page.refuseSort();
		Map<Long, Long> seen = seenByNetwork(user);
		if (networkId != null) {
			if (!seen.containsKey(networkId)) {
				throw new BusinessException(ErrorCode.NOT_FOUND);
			}
			seen = Map.of(networkId, seen.get(networkId));
		}
		Map<Long, Supplier> suppliers = shown(seen);
		return news.visibleOf(suppliers.keySet(), PageRequest.of(page.page(), page.size())).map(notice -> {
			Supplier supplier = suppliers.get(notice.companyId());
			return new NewsResponse(notice.id(), notice.type(), notice.product(), supplier.name(), notice.oldPrice(),
					notice.newPrice(), notice.id() > supplier.lastSeenId(), notice.createdAt());
		});
	}

	/**
	 * Only the networks whose notices are shown today: what nobody could see stays new. It never passes
	 * the last notice that exists, so a huge number cannot hide the next ones.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	void markSeen(SignedInUser user, SeenNewsRequest request) {
		var networkIds = shown(seenByNetwork(user)).values().stream().map(Supplier::networkId).toList();
		if (networkIds.isEmpty()) {
			return;
		}
		members.markSeen(user.companyId(), networkIds, MemberStatus.ACTIVE,
				Math.min(request.lastSeenId(), news.lastId()));
	}

	/** The last notice seen in each network where the company is a member. */
	private Map<Long, Long> seenByNetwork(SignedInUser user) {
		return members.findSeen(user.companyId(), MemberStatus.ACTIVE)
			.stream()
			.collect(Collectors.toMap(SeenRow::getNetworkId, SeenRow::getLastSeenId));
	}

	/**
	 * By company, those of these networks that sell today and are not suspended, as in their catalog.
	 * They are left out before asking for the page, so that the total is right.
	 */
	private Map<Long, Supplier> shown(Map<Long, Long> seen) {
		var owners = networks.findByIdIn(seen.keySet())
			.stream()
			.collect(Collectors.toMap(Network::companyId, Function.identity()));
		var summaries = directory.summariesOf(owners.keySet());
		return owners.values()
			.stream()
			.filter(network -> {
				var company = summaries.get(network.companyId());
				return company.sellsToCompanies() && !company.suspended();
			})
			.collect(Collectors.toMap(Network::companyId, network -> new Supplier(network.id(),
					summaries.get(network.companyId()).name(), seen.get(network.id()))));
	}

}
