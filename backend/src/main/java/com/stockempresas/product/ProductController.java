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

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.FixedOrder;
import com.stockempresas.shared.PageQuery;

/** Only the own products. The stock changes apart, in StockMovementController, where each change leaves a movement. */
@Tag(name = "Productos", description = "Los productos de mi empresa, con su precio y publicación.")
@RestController
@RequestMapping("/api/v1/products")
class ProductController {

	private final ProductService products;

	ProductController(ProductService products) {
		this.products = products;
	}

	@Operation(summary = "Crear un producto",
			description = "El código y el código de barras no se repiten dentro de la empresa. Errores propios: CODE_TAKEN y "
				+ "BARCODE_TAKEN (409). Quién puede: operador, supervisor o administrador.")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ProductResponse create(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody CreateProductRequest request) {
		return ProductResponse.of(products.create(user, request));
	}

	@Operation(summary = "Listar productos",
			description = "Con stock, reservado y disponible. Quién puede: operador, supervisor o administrador.")
	@GetMapping
	PagedModel<ProductResponse> list(@AuthenticationPrincipal SignedInUser user, @Valid ProductFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(products.list(user, filter, page).map(ProductResponse::of));
	}

	@Operation(summary = "Ver un producto",
			description = "Incluye la version que se manda al editar. Quién puede: operador, supervisor o "
				+ "administrador.")
	@GetMapping("/{id}")
	ProductResponse find(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id) {
		return ProductResponse.of(products.find(user, id));
	}

	@Operation(summary = "Editar un producto",
			description = "Pide la version vista. Errores propios: CODE_TAKEN, BARCODE_TAKEN y VERSION_CONFLICT si otra persona "
				+ "lo cambió (409), y BUSY (503). Quién puede: operador, supervisor o administrador.")
	@PutMapping("/{id}")
	ProductResponse edit(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody EditProductRequest request) {
		return ProductResponse.of(products.edit(user, id, request));
	}

	@Operation(summary = "Cambiar el precio",
			description = "Queda guardado en el historial de precios. Pide la version vista. Errores propios: VERSION_CONFLICT "
				+ "(409) y BUSY (503). Quién puede: operador, supervisor o administrador.")
	@PutMapping("/{id}/price")
	ProductResponse changePrice(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ChangePriceRequest request) {
		return ProductResponse.of(products.changePrice(user, id, request));
	}

	@Operation(summary = "Publicar o dejar de publicar",
			description = "Publicar pide tener precio; dejar de publicar, no. Pide la version vista. Errores propios: "
				+ "COMPANY_DOES_NOT_SELL y COMPANY_SUSPENDED (403), PRICE_REQUIRED y VERSION_CONFLICT (409) y BUSY (503). Quién puede: "
				+ "operador, supervisor o administrador; para publicar, además, la empresa tiene que vender a otras.")
	@PutMapping("/{id}/publication")
	ProductResponse changePublication(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ChangePublicationRequest request) {
		return ProductResponse.of(products.changePublication(user, id, request));
	}

	@Operation(summary = "Ver el historial de precios",
			description = "Del más nuevo al más viejo. Quién puede: operador, supervisor o administrador.")
	@FixedOrder
	@GetMapping("/{id}/price-changes")
	PagedModel<PriceChangeResponse> priceChanges(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid PageQuery page) {
		return new PagedModel<>(products.priceChanges(user, id, page));
	}

}
