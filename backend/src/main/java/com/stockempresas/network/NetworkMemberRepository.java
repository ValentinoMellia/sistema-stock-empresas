package com.stockempresas.network;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;

/** Every search asks for the company of the session, or for its network. */
interface NetworkMemberRepository extends Repository<NetworkMember, NetworkMember.Key> {

	NetworkMember save(NetworkMember member);

	void flush();

	void delete(NetworkMember member);

	/**
	 * A page and its total. The specification must come from NetworkMemberSpecifications, which
	 * always asks for the network or for the company.
	 */
	Page<NetworkMember> findAll(Specification<NetworkMember> specification, Pageable pageable);

	/** The networks where the company has that status, with the last notice that it saw in each. */
	@Query("""
			select m.id.networkId as networkId, m.lastSeenId as lastSeenId from NetworkMember m
			where m.id.companyId = :companyId and m.status = :status""")
	List<SeenRow> findSeen(Long companyId, MemberStatus status);

	/**
	 * One statement that does not read the row first: of two at once, the greatest one stays. It never
	 * goes back.
	 */
	@Modifying
	@Query("""
			update NetworkMember m set m.lastSeenId = greatest(m.lastSeenId, :lastSeenId)
			where m.id.companyId = :companyId and m.id.networkId in :networkIds and m.status = :status""")
	void markSeen(Long companyId, Collection<Long> networkIds, MemberStatus status, long lastSeenId);

	/** Waits for whoever is changing the row, up to 3 seconds, and reads it as they left it. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select m from NetworkMember m where m.id.networkId = :networkId and m.id.companyId = :companyId")
	Optional<NetworkMember> findForUpdate(Long networkId, Long companyId);

	interface SeenRow {

		Long getNetworkId();

		long getLastSeenId();

	}

}
