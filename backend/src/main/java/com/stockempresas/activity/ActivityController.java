package com.stockempresas.activity;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.FixedOrder;
import com.stockempresas.shared.PageQuery;

/** The company comes from the session, never from the address. */
@Tag(name = "Actividad", description = "Quién hizo cada cosa en los envíos, pedidos, stock y precios.")
@RestController
@RequestMapping("/api/v1/activity")
class ActivityController {

	private final ActivityService activity;

	ActivityController(ActivityService activity) {
		this.activity = activity;
	}

	@Operation(summary = "Ver la actividad",
			description = "Lo hecho en los envíos y pedidos de mi empresa, y en el stock y los precios de mis productos, "
				+ "del más nuevo al más viejo. Se filtra por persona, tipo y fechas (from y to, en UTC, con los dos "
				+ "extremos): sin fechas, los últimos 7 días; como mucho, 90. De lo que hizo la otra empresa va su nombre, no el de la persona. "
				+ "Errores propios: BUSY (503). Quién puede: supervisor o administrador.")
	@FixedOrder
	@GetMapping
	PagedModel<ActivityResponse> list(@AuthenticationPrincipal SignedInUser user, @Valid ActivityFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(activity.list(user, filter, page));
	}

}
