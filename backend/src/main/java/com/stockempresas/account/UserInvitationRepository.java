package com.stockempresas.account;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface UserInvitationRepository extends Repository<UserInvitation, Long> {

	/** Without a lock: whoever changes an invitation already holds its company. */
	@Query("select i from UserInvitation i where i.company.id = :companyId and i.email = :email and i.usedAt is null")
	Optional<UserInvitation> findPending(Long companyId, String email);

	/** Also the expired ones. */
	@Query("select i from UserInvitation i where i.company.id = :companyId and i.usedAt is null")
	Page<UserInvitation> findAllPending(Long companyId, Pageable pageable);

	UserInvitation save(UserInvitation invitation);

}
