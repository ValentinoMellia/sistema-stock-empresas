package com.stockempresas.network;

import org.springframework.data.jpa.domain.Specification;

/** The conditions of the list of members, one method each. */
final class NetworkMemberSpecifications {

	private NetworkMemberSpecifications() {
	}

	/** The network is not one of the filters: it is always there. */
	static Specification<NetworkMember> matching(Long networkId, MemberFilter filter) {
		return ofNetwork(networkId).and(inStatus(filter.status()));
	}

	private static Specification<NetworkMember> ofNetwork(Long networkId) {
		return (member, query, builder) -> builder.equal(member.get("id").get("networkId"), networkId);
	}

	private static Specification<NetworkMember> inStatus(MemberStatus status) {
		if (status == null) {
			return Specification.unrestricted();
		}
		return (member, query, builder) -> builder.equal(member.get("status"), status);
	}

}
