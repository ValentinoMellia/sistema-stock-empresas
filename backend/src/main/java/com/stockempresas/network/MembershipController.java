package com.stockempresas.network;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.FixedOrder;
import com.stockempresas.shared.PageQuery;

/** The networks of other companies where the company of the session was invited or is. */
@Tag(name = "Membresías", description = "Las redes de otras empresas donde me invitaron o estoy.")
@RestController
@RequestMapping("/api/v1/memberships")
class MembershipController {

	private final NetworkService networks;

	MembershipController(NetworkService networks) {
		this.networks = networks;
	}

	@Operation(summary = "Listar mis membresías",
			description = "Invitaciones pendientes y redes en las que estoy. Quién puede: operador, supervisor o "
				+ "administrador.")
	@FixedOrder
	@GetMapping
	PagedModel<MembershipResponse> list(@AuthenticationPrincipal SignedInUser user, MemberFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(networks.memberships(user, filter, page));
	}

	/**
	 * This and the next two answer 404 if that network did not invite the company, and 409 INVALID_STATUS if the
	 * invitation or membership already changed.
	 */
	@Operation(summary = "Aceptar una invitación",
			description = "La empresa pasa a recibir las novedades. Quién puede: administrador.")
	@PostMapping("/{networkId}/accept")
	MembershipResponse accept(@AuthenticationPrincipal SignedInUser user, @PathVariable Long networkId) {
		return networks.accept(user, networkId);
	}

	@Operation(summary = "Rechazar una invitación",
			description = "La empresa no entra a la red. Quién puede: administrador.")
	@PostMapping("/{networkId}/reject")
	MembershipResponse reject(@AuthenticationPrincipal SignedInUser user, @PathVariable Long networkId) {
		return networks.reject(user, networkId);
	}

	@Operation(summary = "Salir de una red",
			description = "Deja de recibir sus novedades. Quién puede: administrador.")
	@PostMapping("/{networkId}/leave")
	MembershipResponse leave(@AuthenticationPrincipal SignedInUser user, @PathVariable Long networkId) {
		return networks.leave(user, networkId);
	}

}
