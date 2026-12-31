package com.stockempresas.account;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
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

	/** Up to 3 seconds: whoever asks already holds a company. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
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

	/**
	 * It has to be the first read of the person. Saving writes every column, so a copy read before the
	 * lock would erase the failed attempts that AuthService counted meanwhile. Up to 3 seconds: whoever
	 * asks already holds the company.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select u from AppUser u where u.id = :id and u.company.id = :companyId")
	Optional<AppUser> findByIdAndCompanyIdForUpdate(Long id, Long companyId);

	/**
	 * And of a company that is not suspended. Only answers yes or no: reading the person would keep a copy
	 * without a lock (see above).
	 */
	@Query("""
			select count(u) > 0 from AppUser u
			where u.id = :id and u.company.id = :companyId and u.role = Role.ADMIN and u.active = true
			and u.company.suspendedAt is null""")
	boolean isActiveAdministrator(Long id, Long companyId);

	/** Without confirming the email nobody signs in, so that administrator does not count. */
	@Query("""
			select count(u) > 0 from AppUser u
			where u.company.id = :companyId and u.id <> :id
			and u.role = Role.ADMIN and u.active = true and u.emailConfirmedAt is not null""")
	boolean hasAnotherActiveAdministrator(Long companyId, Long id);

	/** Only the ids: whoever asks writes them in the log. */
	@Query("""
			select u.id from AppUser u
			where u.role = Role.PLATFORM_ADMIN and u.active = true and u.email <> :email order by u.id""")
	List<Long> findOtherActivePlatformAdministrators(String email);

	/** Active or not. */
	@Query("select u from AppUser u where u.company.id = :companyId")
	Page<AppUser> findByCompanyId(Long companyId, Pageable pageable);

	/** Only the names, and all of them in one query. */
	@Query("select u.id as id, u.name as name from AppUser u where u.id in :ids")
	List<UserName> findNames(Collection<Long> ids);

	/** As findNames, but of the people of other companies it reads only the company. */
	@Query("""
			select u.id as id, case when c.id = :companyId then u.name end as name,
			case when c.id <> :companyId then c.name end as otherCompany
			from AppUser u left join u.company c where u.id in :ids""")
	List<UserOrCompany> findNamesSeenBy(Long companyId, Collection<Long> ids);

	AppUser save(AppUser user);

	void delete(AppUser user);

	void flush();

	interface UserName {

		Long getId();

		String getName();

	}

	interface UserOrCompany extends UserName {

		String getOtherCompany();

	}

}
