package com.stockempresas.product;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PlainText;

/** The address is of a company, but the products live in this module. */
@RestController
@RequestMapping("/api/v1/companies/{id}/catalog")
class CatalogController {

	private final ProductService products;

	CatalogController(ProductService products) {
		this.products = products;
	}

	@GetMapping
	PagedModel<CatalogResponse> list(@PathVariable Long id, @Valid CatalogFilter filter, @Valid PageQuery page) {
		return new PagedModel<>(products.catalog(id, filter, page).map(CatalogResponse::of));
	}

	/** A null or empty text does not filter. */
	record CatalogFilter(@Size(max = 160, message = "Puede tener hasta 160 caracteres") @PlainText String q) {

		CatalogFilter {
			q = q == null ? "" : q.strip();
		}

	}

}
