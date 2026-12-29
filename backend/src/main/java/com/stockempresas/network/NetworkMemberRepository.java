package com.stockempresas.network;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;

/** Every search asks for the network, which comes from the company of the session. */
interface NetworkMemberRepository extends Repository<NetworkMember, NetworkMember.Key> {

	NetworkMember save(NetworkMember member);

	void flush();

	void delete(NetworkMember member);

	/** Null "status" does not filter. */
	@Query("""
			select m from NetworkMember m
			where m.id.networkId = :networkId and (:status is null or m.status = :status)""")
	Page<NetworkMember> findPage(Long networkId, MemberStatus status, Pageable pageable);

	/** Waits for whoever is changing the row, up to 3 seconds, and reads it as they left it. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select m from NetworkMember m where m.id.networkId = :networkId and m.id.companyId = :companyId")
	Optional<NetworkMember> findForUpdate(Long networkId, Long companyId);

}
