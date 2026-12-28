package com.stockempresas.account;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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

	/**
	 * Everyone that a registration can replace: the account of the email and the people of the company with
	 * the CUIT. Locks the rows, so nobody confirms meanwhile. Always in the same order: two registrations
	 * that need the same rows would otherwise block each other.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
			select u from AppUser u
			where u.email = :email or u.company.id = (select c.id from Company c where c.cuit = :cuit)
			order by u.id""")
	List<AppUser> findByEmailOrCuitForUpdate(String email, String cuit);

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

	@Query("select u from AppUser u where u.id = :id and u.company.id = :companyId")
	Optional<AppUser> findByIdAndCompanyId(Long id, Long companyId);

	/** The same rule as AppUser.activeAdministrator. */
	@Query("""
			select count(u) > 0 from AppUser u
			where u.company.id = :companyId and u.id <> :id
			and u.role = Role.ADMIN and u.active = true and u.emailConfirmedAt is not null""")
	boolean hasAnotherActiveAdministrator(Long companyId, Long id);

	/** Active or not. */
	@Query("select u from AppUser u where u.company.id = :companyId")
	Page<AppUser> findByCompanyId(Long companyId, Pageable pageable);

	AppUser save(AppUser user);

	void delete(AppUser user);

	void flush();

}
