package com.stockempresas.network;

import org.springframework.data.jpa.domain.Specification;

/** The conditions of the lists of network members, one method each. */
final class NetworkMemberSpecifications {

	private NetworkMemberSpecifications() {
	}

	/** The rows of one company in the networks of others. The company is always there too. */
	static Specification<NetworkMember> matchingCompany(Long companyId, MemberFilter filter) {
		return ofCompany(companyId).and(inStatus(filter.status()));
	}

	/** The network is not one of the filters: it is always there. */
	static Specification<NetworkMember> matching(Long networkId, MemberFilter filter) {
		return ofNetwork(networkId).and(inStatus(filter.status()));
	}

	private static Specification<NetworkMember> ofNetwork(Long networkId) {
		return (member, query, builder) -> builder.equal(member.get("id").get("networkId"), networkId);
	}

	private static Specification<NetworkMember> ofCompany(Long companyId) {
		return (member, query, builder) -> builder.equal(member.get("id").get("companyId"), companyId);
	}

	private static Specification<NetworkMember> inStatus(MemberStatus status) {
		if (status == null) {
			return Specification.unrestricted();
		}
		return (member, query, builder) -> builder.equal(member.get("status"), status);
	}

}
