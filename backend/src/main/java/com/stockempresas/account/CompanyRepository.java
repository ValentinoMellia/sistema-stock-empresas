package com.stockempresas.account;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;

interface CompanyRepository extends Repository<Company, Long> {

	Optional<Company> findByCuit(String cuit);

	Company findById(Long id);

	/**
	 * Changes to one company or to its people go one by one until the transaction ends. Waits up to 3
	 * seconds, as ProductRepository does. Then the answer is BUSY.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select c from Company c where c.id = :id")
	Company findByIdForUpdate(Long id);

	/**
	 * Keeps the company as it is until the transaction ends. Many can hold it at once: they do not wait for each other,
	 * only for whoever is changing the company, with the same limit.
	 */
	@Lock(LockModeType.PESSIMISTIC_READ)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select c from Company c where c.id = :id")
	Company findByIdForShare(Long id);

	/**
	 * The companies that a registration is about to delete, before looking at them: a suspension in progress would be
	 * lost with the row. It leaves out the confirmed ones, which stay. The people go first, already locked: a company
	 * without confirming has nobody who can sign in and lock it in the other order.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("""
			select c from Company c
			where c.id in (select u.company.id from AppUser u where u in :people and u.emailConfirmedAt is null)
			order by c.id""")
	List<Company> findUnconfirmedForUpdate(List<AppUser> people);

	Company save(Company company);

	void delete(Company company);

	/** Visible: not suspended, and at least one of its people confirmed the email. */
	String VISIBLE = """
			c.suspendedAt is null
			and exists (select 1 from AppUser u where u.company = c and u.emailConfirmedAt is not null)""";

	@Query("select c from Company c where c.id = :id and " + VISIBLE)
	Optional<Company> findVisible(Long id);

	/** Both things: only if it is visible, and it stays as it is, as in findByIdForShare. */
	@Lock(LockModeType.PESSIMISTIC_READ)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select c from Company c where c.id = :id and " + VISIBLE)
	Optional<Company> findVisibleForShare(Long id);

	/**
	 * A part of the name, ignoring case, or the whole CUIT. locate has no wildcards, so "%" and "_"
	 * are searched as they are, and an empty text is found in every name. Null "sells" does not filter.
	 */
	@Query("select c from Company c where " + VISIBLE + """
			\s and c.id <> :exceptId
			and (:sells is null or c.sellsToCompanies = :sells)
			and (locate(lower(:q), lower(c.name)) > 0 or c.cuit = :q)""")
	Page<Company> search(Long exceptId, String q, Boolean sells, Pageable pageable);

	/** Only for the platform: it does not look at who is visible. */
	Page<Company> findAll(Specification<Company> specification, Pageable pageable);

}
