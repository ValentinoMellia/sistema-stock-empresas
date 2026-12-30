package com.stockempresas.account;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.shared.PageQuery;

/** The companies as the platform sees them. What one company sees of another is in CompanyController. */
@Tag(name = "Plataforma", description = "Ver las empresas registradas, suspenderlas y reactivarlas.")
@RestController
@RequestMapping("/api/v1/platform/companies")
class PlatformCompanyController {

	private final PlatformCompanyService companies;

	PlatformCompanyController(PlatformCompanyService companies) {
		this.companies = companies;
	}

	@Operation(summary = "Ver las empresas registradas",
			description = "Todas, también las suspendidas y las que no confirmaron el mail. Se filtra por nombre, o por "
				+ "CUIT entero con guiones o sin ellos, y por estado. Quién puede: administrador de la plataforma.")
	@GetMapping
	PagedModel<PlatformCompanyResponse> list(@Valid PlatformCompanyFilter filter, @Valid PageQuery page) {
		return new PagedModel<>(companies.list(filter, page));
	}

	@Operation(summary = "Suspender una empresa",
			description = "Pide el motivo, que su gente ve al querer ingresar. Pierden la sesión en el pedido siguiente, "
				+ "la empresa deja de aparecer y no recibe pedidos. Lo que estaba en curso queda en pausa. Errores "
				+ "propios: INVALID_STATUS si ya estaba suspendida (409), y BUSY (503). Quién puede: administrador de la "
				+ "plataforma.")
	@PostMapping("/{id}/suspend")
	PlatformCompanyResponse suspend(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody SuspendCompanyRequest request) {
		return companies.suspend(user, id, request);
	}

	@Operation(summary = "Reactivar una empresa",
			description = "No lleva cuerpo. Su gente puede volver a ingresar, y todo sigue donde estaba. Errores propios: "
				+ "INVALID_STATUS si no estaba suspendida (409), y BUSY (503). Quién puede: administrador de la "
				+ "plataforma.")
	@PostMapping("/{id}/reactivate")
	PlatformCompanyResponse reactivate(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id) {
		return companies.reactivate(user, id);
	}

}
