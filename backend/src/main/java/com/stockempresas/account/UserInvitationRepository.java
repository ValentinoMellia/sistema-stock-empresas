package com.stockempresas.account;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;

interface UserInvitationRepository extends Repository<UserInvitation, Long> {

	@Query("select i from UserInvitation i join fetch i.company where i.tokenHash = :tokenHash")
	Optional<UserInvitation> findByTokenHash(String tokenHash);

	/** Up to 3 seconds, as AppUserRepository does: whoever asks already holds the company. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select i from UserInvitation i where i.tokenHash = :tokenHash")
	Optional<UserInvitation> findByTokenHashForUpdate(String tokenHash);

	/** Without a lock: whoever changes an invitation already holds its company. */
	@Query("select i from UserInvitation i where i.company.id = :companyId and i.email = :email and i.usedAt is null")
	Optional<UserInvitation> findPending(Long companyId, String email);

	/** Also the expired ones. */
	@Query("select i from UserInvitation i where i.company.id = :companyId and i.usedAt is null")
	Page<UserInvitation> findAllPending(Long companyId, Pageable pageable);

	UserInvitation save(UserInvitation invitation);

}
