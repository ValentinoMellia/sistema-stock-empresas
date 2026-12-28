package com.stockempresas.product;

import java.math.BigDecimal;
import java.time.Clock;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyService;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.account.UserDirectory;
import com.stockempresas.product.CatalogController.CatalogFilter;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.InvalidFieldException;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PageRequestFactory;

/**
 * The company and the person always come from the session, never from the screen. The exception is
 * the catalog, where the company to look at comes from the address.
 */
@Service
class ProductService {

	private static final PageRequestFactory PAGES = new PageRequestFactory(Sort.Order.asc("name"),
			Sort.Order.asc("code"), Sort.Order.asc("stock"), Sort.Order.asc("price").nullsLast());

	private static final PageRequestFactory CATALOG_PAGES = new PageRequestFactory(Sort.Order.asc("name"),
			Sort.Order.asc("price"));

	private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "id");

	private final ProductRepository products;

	private final StockMovementRepository movements;

	private final CatalogChangeRepository changes;

	private final UserDirectory people;

	private final CompanyService companies;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	ProductService(ProductRepository products, StockMovementRepository movements, CatalogChangeRepository changes,
			UserDirectory people, CompanyService companies, ApplicationEventPublisher events, Clock clock) {
		this.products = products;
		this.movements = movements;
		this.changes = changes;
		this.people = people;
		this.companies = companies;
		this.events = events;
		this.clock = clock;
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	Product create(SignedInUser user, CreateProductRequest request) {
		Product product = new Product(user.companyId(), request.code(), request.name(), request.barcode(),
				request.initialStock());
		if (request.price() != null) {
			product.changePrice(request.price());
		}
		products.save(product);
		flush();
		// The database does not accept a movement of zero units.
		if (product.stock() > 0) {
			movements.save(new StockMovement(product, MovementType.INITIAL_STOCK, product.stock(), user.id(),
					clock.instant()));
		}
		if (product.price() != null) {
			events.publishEvent(CatalogChanged.price(product, null, user.id()));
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
	 * What any company sees of another one: the only search of products that is not of the own
	 * company. Whoever does not sell offers nothing, even with products still published.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Page<Product> catalog(Long supplierId, CatalogFilter filter, PageQuery page) {
		Pageable pageable = CATALOG_PAGES.create(page);
		if (!companies.findVisible(supplierId).sellsToCompanies()) {
			return Page.empty(pageable);
		}
		return products.findAll(ProductSpecifications.offeredBy(supplierId, filter.q()), pageable);
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	Product edit(SignedInUser user, Long id, EditProductRequest request) {
		Product product = lock(user, id, request.version());
		product.edit(request.code(), request.name(), request.barcode());
		flush();
		return product;
	}

	/** Every change of price leaves its notice, saved by CatalogChangeListener in this transaction. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	Product changePrice(SignedInUser user, Long id, ChangePriceRequest request) {
		Product product = lock(user, id, request.version());
		BigDecimal oldPrice = product.price();
		if (product.changePrice(request.price())) {
			flush();
			events.publishEvent(CatalogChanged.price(product, oldPrice, user.id()));
		}
		return product;
	}

	/** Whoever stopped selling can still stop offering, so only publishing asks for it. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	Product changePublication(SignedInUser user, Long id, ChangePublicationRequest request) {
		if (request.published()) {
			user.requireSelling();
		}
		Product product = lock(user, id, request.version());
		if (product.changePublication(request.published())) {
			flush();
			events.publishEvent(CatalogChanged.publication(product, user.id()));
		}
		return product;
	}

	/** It has only one order, as the history of the stock. Publishing is not a change of price. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Page<PriceChangeResponse> priceChanges(SignedInUser user, Long id, PageQuery page) {
		if (page.sort() != null && !page.sort().isEmpty()) {
			throw new InvalidFieldException("sort", "Esta lista no se puede ordenar");
		}
		Product product = find(user, id);
		var rows = changes.findByProductIdAndCompanyIdAndType(product.id(), user.companyId(), CatalogChangeType.PRICE,
				PageRequest.of(page.page(), page.size(), NEWEST_FIRST));
		var names = people.namesOf(rows.map(CatalogChange::userId).toSet());
		return rows.map(change -> PriceChangeResponse.of(change, names.get(change.userId())));
	}

	/**
	 * The lock is the first read of the product. The version alone is not enough: a sale does not
	 * change it, so saving a product read before the sale would bring the old stock back.
	 */
	private Product lock(SignedInUser user, Long id, long seenVersion) {
		Product product = products.findByIdAndCompanyIdForUpdate(id, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		if (product.version() != seenVersion) {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}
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
