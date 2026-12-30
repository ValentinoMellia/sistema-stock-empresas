package com.stockempresas.product;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import com.stockempresas.product.PurchaseProducts.PublishedProduct;
import com.stockempresas.product.PurchaseProducts.StockLevel;

/** The queries of {@link PurchaseProducts}. Only the data that is needed, and always of one company. */
interface PurchaseProductRepository extends Repository<Product, Long> {

	@Query("""
			select p.id, p.name, p.barcode, p.price from Product p
			where p.companyId = :companyId and p.id in :ids and p.published = true order by p.id""")
	List<PublishedProduct> findPublished(Long companyId, Collection<Long> ids);

	@Query("select p.id, p.stock, p.stock - p.reserved from Product p where p.companyId = :companyId and p.id in :ids")
	List<StockLevel> findStock(Long companyId, Collection<Long> ids);

}
