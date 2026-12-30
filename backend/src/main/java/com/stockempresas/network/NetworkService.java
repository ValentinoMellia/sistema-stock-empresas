package com.stockempresas.network;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyDirectory;
import com.stockempresas.account.CompanyDirectory.CompanySummary;
import com.stockempresas.account.CompanyResponse;
import com.stockempresas.account.CompanyService;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.product.CatalogNews;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.InvalidFieldException;
import com.stockempresas.shared.PageQuery;

/**
 * The operations on the own network never take its id: it is the one of the company of the session.
 * The memberships are the rows of that company in the networks of others.
 */
@Service
class NetworkService {

	private static final Sort NEWEST_INVITATION_FIRST = Sort.by(Sort.Order.desc("invitedAt"),
			Sort.Order.asc("id.companyId"));

	private static final Sort NEWEST_MEMBERSHIP_FIRST = Sort.by(Sort.Order.desc("invitedAt"),
			Sort.Order.asc("id.networkId"));

	private final NetworkRepository networks;

	private final NetworkMemberRepository members;

	private final CompanyService companies;

	private final CompanyDirectory directory;

	private final CatalogNews news;

	private final Clock clock;

	NetworkService(NetworkRepository networks, NetworkMemberRepository members, CompanyService companies,
			CompanyDirectory directory, CatalogNews news, Clock clock) {
		this.networks = networks;
		this.members = members;
		this.companies = companies;
		this.directory = directory;
		this.news = news;
		this.clock = clock;
	}

	/** 404 NOT_FOUND if the company has no network. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Network find(SignedInUser user) {
		return own(user);
	}

	/**
	 * It does not ask first whether there is one: two administrators creating it at once would both
	 * be told that there is none. The database decides, and the second one gets a 409 NETWORK_EXISTS.
	 * A company that does not sell gets a 403.
	 */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional
	Network create(SignedInUser user, CreateNetworkRequest request) {
		companies.requireSellingAdministrator(user);
		Network network = networks.save(new Network(user.companyId(), request.name()));
		try {
			networks.flush();
		}
		catch (DataIntegrityViolationException ex) {
			throw translated(ex, "network_company_id_key", ErrorCode.NETWORK_EXISTS);
		}
		return network;
	}

	/** It has only one order. Suspended companies keep their place, so their names come from the directory. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Page<NetworkMemberResponse> members(SignedInUser user, MemberFilter filter, PageQuery page) {
		page.refuseSort();
		var rows = members.findAll(NetworkMemberSpecifications.matching(own(user).id(), filter),
				PageRequest.of(page.page(), page.size(), NEWEST_INVITATION_FIRST));
		var summaries = directory.summariesOf(rows.map(NetworkMember::companyId).toList());
		return rows.map(member -> {
			var company = summaries.get(member.companyId());
			return new NetworkMemberResponse(member.companyId(), company.name(), company.type(), member.status());
		});
	}

	/**
	 * Whoever rejected or left keeps their row, which goes back to invited. The own company is a 400, one
	 * that cannot be seen a 404, one already invited or in a 409 ALREADY_INVITED, and a company that does
	 * not sell a 403.
	 */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional
	NetworkMemberResponse invite(SignedInUser user, InviteMemberRequest request) {
		companies.requireSellingAdministrator(user);
		Network network = own(user);
		if (request.companyId().equals(user.companyId())) {
			throw new InvalidFieldException("companyId", "Tiene que ser otra empresa");
		}
		CompanyResponse company = companies.findVisible(request.companyId());
		NetworkMember member = members.findForUpdate(network.id(), company.id())
			.map(known -> {
				if (!known.inviteAgain(clock.instant())) {
					throw new BusinessException(ErrorCode.ALREADY_INVITED);
				}
				return known;
			})
			.orElseGet(() -> add(network, company.id()));
		return new NetworkMemberResponse(company.id(), company.name(), company.type(), member.status());
	}

	/**
	 * Cancels an invitation or takes a member out. The person says what they saw: who wanted to cancel
	 * an invitation does not take out a member that has just accepted it. Who stopped selling can still
	 * do it. If the row is not in the status that was seen: 409 INVALID_STATUS.
	 */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional
	void remove(SignedInUser user, Long companyId, MemberStatus seen) {
		if (seen != MemberStatus.INVITED && seen != MemberStatus.ACTIVE) {
			throw new InvalidFieldException("status", "El valor no es válido.");
		}
		NetworkMember member = members.findForUpdate(own(user).id(), companyId)
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		if (member.status() != seen) {
			throw new BusinessException(ErrorCode.INVALID_STATUS);
		}
		members.delete(member);
	}

	/** Where the company is in the networks of others. It does not need to sell. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Page<MembershipResponse> memberships(SignedInUser user, MemberFilter filter, PageQuery page) {
		page.refuseSort();
		var rows = members.findAll(NetworkMemberSpecifications.matchingCompany(user.companyId(), filter),
				PageRequest.of(page.page(), page.size(), NEWEST_MEMBERSHIP_FIRST));
		var found = networks.findByIdIn(rows.map(NetworkMember::networkId).toList())
			.stream()
			.collect(Collectors.toMap(Network::id, Function.identity()));
		var owners = directory.summariesOf(found.values().stream().map(Network::companyId).toList());
		return rows.map(member -> membership(member, found.get(member.networkId()), owners));
	}

	/** From here on the notices are new: the older ones count as seen. */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional
	MembershipResponse accept(SignedInUser user, Long networkId) {
		return answer(user, networkId,
				(member, network) -> member.accept(clock.instant(), news.lastIdOf(network.companyId())));
	}

	/** The row stays as rejected, so the owner can invite again. */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional
	MembershipResponse reject(SignedInUser user, Long networkId) {
		return answer(user, networkId, (member, network) -> member.reject());
	}

	/** Stops the notices of that network. Only an invitation brings the company back. */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional
	MembershipResponse leave(SignedInUser user, Long networkId) {
		return answer(user, networkId, (member, network) -> member.leave());
	}

	/**
	 * What the invited company does with its row. It locks it before looking at its status, as remove
	 * does: a cancellation at the same time finds the new status, or leaves no row to find. A network
	 * that does not exist and one that did not invite the company are the same 404.
	 */
	private MembershipResponse answer(SignedInUser user, Long networkId,
			BiPredicate<NetworkMember, Network> action) {
		NetworkMember member = members.findForUpdate(networkId, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		Network network = networks.findByIdIn(List.of(networkId)).getFirst();
		if (!action.test(member, network)) {
			throw new BusinessException(ErrorCode.INVALID_STATUS);
		}
		return membership(member, network, directory.summariesOf(List.of(network.companyId())));
	}

	/** Two invitations at once find no row, and the primary key stops the second one. */
	private NetworkMember add(Network network, Long companyId) {
		NetworkMember member = members.save(new NetworkMember(network.id(), companyId, clock.instant()));
		try {
			members.flush();
		}
		catch (DataIntegrityViolationException ex) {
			throw translated(ex, "network_member_pkey", ErrorCode.ALREADY_INVITED);
		}
		return member;
	}

	private MembershipResponse membership(NetworkMember member, Network network, Map<Long, CompanySummary> owners) {
		return new MembershipResponse(network.id(), network.name(), owners.get(network.companyId()).name(),
				member.status(), member.since());
	}

	private Network own(SignedInUser user) {
		return networks.findByCompanyId(user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
	}

	/** Only that constraint has an answer of its own: any other failure goes on as it came. */
	private RuntimeException translated(DataIntegrityViolationException failure, String constraint, ErrorCode code) {
		boolean broke = failure.getCause() instanceof ConstraintViolationException broken
				&& constraint.equals(broken.getConstraintName());
		return broke ? new BusinessException(code) : failure;
	}

}
