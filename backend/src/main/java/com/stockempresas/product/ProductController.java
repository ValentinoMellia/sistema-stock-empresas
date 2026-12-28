package com.stockempresas.product;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.PageQuery;

@RestController
@RequestMapping("/api/v1/products")
class ProductController {

	private final ProductService products;

	ProductController(ProductService products) {
		this.products = products;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ProductResponse create(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody CreateProductRequest request) {
		return ProductResponse.of(products.create(user, request));
	}

	@GetMapping
	PagedModel<ProductResponse> list(@AuthenticationPrincipal SignedInUser user, @Valid ProductFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(products.list(user, filter, page).map(ProductResponse::of));
	}

	@GetMapping("/{id}")
	ProductResponse find(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id) {
		return ProductResponse.of(products.find(user, id));
	}

	@PutMapping("/{id}")
	ProductResponse edit(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody EditProductRequest request) {
		return ProductResponse.of(products.edit(user, id, request));
	}

	@PutMapping("/{id}/price")
	ProductResponse changePrice(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ChangePriceRequest request) {
		return ProductResponse.of(products.changePrice(user, id, request));
	}

	@PutMapping("/{id}/publication")
	ProductResponse changePublication(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ChangePublicationRequest request) {
		return ProductResponse.of(products.changePublication(user, id, request));
	}

	@GetMapping("/{id}/price-changes")
	PagedModel<PriceChangeResponse> priceChanges(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid PageQuery page) {
		return new PagedModel<>(products.priceChanges(user, id, page));
	}

}
