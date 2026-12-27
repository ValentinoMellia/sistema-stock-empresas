package com.stockempresas.product;

import java.time.Clock;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PageRequestFactory;

/** The company and the person always come from the session, never from the screen. */
@Service
class ProductService {

	private static final PageRequestFactory PAGES = new PageRequestFactory(Sort.Order.asc("name"),
			Sort.Order.asc("code"), Sort.Order.asc("stock"), Sort.Order.asc("price").nullsLast());

	private final ProductRepository products;

	private final StockMovementRepository movements;

	private final Clock clock;

	ProductService(ProductRepository products, StockMovementRepository movements, Clock clock) {
		this.products = products;
		this.movements = movements;
		this.clock = clock;
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	Product create(SignedInUser user, CreateProductRequest request) {
		Product product = products.save(new Product(user.companyId(), request.code(), request.name(),
				request.barcode(), request.initialStock()));
		flush();
		// The database does not accept a movement of zero units.
		if (product.stock() > 0) {
			movements.save(new StockMovement(product, MovementType.INITIAL_STOCK, product.stock(), user.id(),
					clock.instant()));
		}
		return product;
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Product find(SignedInUser user, Long id) {
		return products.findByIdAndCompanyId(id, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Page<Product> list(SignedInUser user, ProductFilter filter, PageQuery page) {
		return products.findAll(ProductSpecifications.matching(user.companyId(), filter), PAGES.create(page));
	}

	/**
	 * The lock is the first read of the product. The version alone is not enough: a sale does not
	 * change it, so saving a product read before the sale would bring the old stock back.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	Product edit(SignedInUser user, Long id, EditProductRequest request) {
		Product product = products.findByIdAndCompanyIdForUpdate(id, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		if (product.version() != request.version()) {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}
		product.edit(request.code(), request.name(), request.barcode());
		flush();
		return product;
	}

	/**
	 * Sends the changes to the database now. It decides if a code is repeated: when two people save
	 * the same one at once, asking before saving would answer "free" to both.
	 * It also leaves the new version in the product.
	 */
	private void flush() {
		try {
			products.flush();
		}
		// Two editions that exchange their codes wait for each other, and PostgreSQL stops one of them.
		catch (CannotAcquireLockException ex) {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}
		catch (DataIntegrityViolationException ex) {
			String constraint = ex.getCause() instanceof ConstraintViolationException broken ? broken.getConstraintName() : null;
			if ("product_company_id_code_key".equals(constraint)) {
				throw new BusinessException(ErrorCode.CODE_TAKEN);
			}
			if ("product_company_id_barcode_key".equals(constraint)) {
				throw new BusinessException(ErrorCode.BARCODE_TAKEN);
			}
			throw ex;
		}
	}

}
