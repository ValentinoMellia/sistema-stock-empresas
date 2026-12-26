package com.stockempresas.product;

import java.time.Clock;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/** The company and the person always come from the session, never from the screen. */
@Service
class ProductService {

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

}
