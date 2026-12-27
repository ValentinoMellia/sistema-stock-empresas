package com.stockempresas.account;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface AppUserRepository extends Repository<AppUser, Long> {

	@Query("select u from AppUser u where u.email = :email")
	Optional<AppUser> findByEmail(String email);

	/**
	 * Registrations of one email go one by one until the transaction ends. Locking the row is not enough:
	 * a new email has none, and a replaced account gets another.
	 */
	@Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(:email, 0))", nativeQuery = true)
	Integer waitForOtherRegistrationsOf(String email);

	/** Locks the row, so nobody confirms the account while it is being replaced. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select u from AppUser u where u.email = :email")
	Optional<AppUser> findByEmailForUpdate(String email);

	/**
	 * Locks the row until the transaction ends, so simultaneous attempts are counted one by one.
	 * The company is not joined: with an outer join Hibernate would read first and lock in a second query.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select u from AppUser u where u.id = :id")
	AppUser findByIdForUpdate(Long id);

	@Query("select u from AppUser u left join fetch u.company where u.id = :id")
	Optional<AppUser> findWithCompany(Long id);

	@Query("select u from AppUser u left join fetch u.company where u.email = :email")
	Optional<AppUser> findWithCompanyByEmail(String email);

	AppUser save(AppUser user);

	void delete(AppUser user);

	void flush();

}
