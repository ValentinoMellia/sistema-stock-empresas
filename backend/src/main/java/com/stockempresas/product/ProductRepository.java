package com.stockempresas.product;

import java.util.Collection;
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

/**
 * Every search asks for the company, so a product of another one is never found. The exception is
 * the catalog, which asks for the company it shows and finds only what that one published.
 */
interface ProductRepository extends Repository<Product, Long> {

	Product save(Product product);

	void flush();

	/**
	 * A page and its total. The specification must come from ProductSpecifications, which always
	 * asks for the company. JpaSpecificationExecutor would also bring ways to skip it.
	 */
	Page<Product> findAll(Specification<Product> specification, Pageable pageable);

	Optional<Product> findByIdAndCompanyId(Long id, Long companyId);

	/**
	 * Waits for whoever is changing the product, and reads it as they left it. Up to 3 seconds: a
	 * row that is never released would keep every connection waiting. Then the answer is BUSY.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select p from Product p where p.id = :id and p.companyId = :companyId")
	Optional<Product> findByIdAndCompanyIdForUpdate(Long id, Long companyId);

	/**
	 * The same for many products. The order is what matters: whoever locks many goes through here, so
	 * two operations with the same products wait for each other and never get stuck.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select p from Product p where p.companyId = :companyId and p.id in :ids order by p.id")
	List<Product> findAllByIdAndCompanyIdForUpdate(Collection<Long> ids, Long companyId);

	/** The same, by barcode, for what a company receives. The codes that it does not have are just not there. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select p from Product p where p.companyId = :companyId and p.barcode in :barcodes order by p.id")
	List<Product> findAllByBarcodeForUpdate(Long companyId, Collection<String> barcodes);

	/**
	 * The two searches above in one, for the operations that change the stock of both companies. The order goes
	 * across the two: one company after the other would leave two shipments that cross waiting for each other.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("""
			select p from Product p where (p.companyId = :senderId and p.id in :ids)
			or (p.companyId = :receiverId and p.barcode in :barcodes) order by p.id""")
	List<Product> findAllOfBothForUpdate(Long senderId, Collection<Long> ids, Long receiverId,
			Collection<String> barcodes);

	/** The codes that look like the ones of CreateProductStep, whoever wrote them. */
	@Query("select p.code from Product p where p.companyId = :companyId and p.code like 'AUTO-%'")
	List<String> findAutomaticCodes(Long companyId);

	@Query("select p.barcode as barcode, p.name as name from Product p where p.companyId = :companyId and p.barcode in :barcodes")
	List<NameRow> findNames(Long companyId, Collection<String> barcodes);

	interface NameRow {

		String getBarcode();

		String getName();

	}

}
