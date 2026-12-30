package com.stockempresas.account;

import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** The own company. What the others see of it is in CompanyController. */
@Tag(name = "Mi empresa", description = "Qué hace mi empresa.")
@RestController
@RequestMapping("/api/v1/company/settings")
class CompanySettingsController {

	private final CompanySettingsService settings;

	CompanySettingsController(CompanySettingsService settings) {
		this.settings = settings;
	}

	@Operation(summary = "Ver los datos de mi empresa",
			description = "Su tipo, si vende a otras empresas y si lleva la mercadería. Quién puede: administrador.")
	@GetMapping
	CompanySettingsResponse find(@AuthenticationPrincipal SignedInUser user) {
		return settings.find(user);
	}

	/** There is no version: if two administrators save at once, the last one stays. */
	@Operation(summary = "Cambiar los datos de mi empresa",
			description = "Se mandan los tres, y ninguno cambia a los otros. Al dejar de vender, el catálogo deja de verse; "
				+ "si vuelve a vender, reaparece igual. Errores propios: OPEN_PURCHASES si quiere dejar de vender y tiene "
				+ "pedidos sin terminar (409), y BUSY (503). Quién puede: administrador.")
	@PutMapping
	CompanySettingsResponse change(@AuthenticationPrincipal SignedInUser user,
			@Valid @RequestBody CompanySettingsRequest request) {
		return settings.change(user, request);
	}

}
