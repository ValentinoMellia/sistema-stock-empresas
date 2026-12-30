package com.stockempresas.network;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.FixedOrder;
import com.stockempresas.shared.PageQuery;

/**
 * The network of the company of the session. No operation takes the id of the network, so nobody can touch
 * the one of another company.
 */
@Tag(name = "Red de avisos", description = "La red propia y las empresas que la integran.")
@RestController
@RequestMapping("/api/v1/network")
class NetworkController {

	private final NetworkService networks;

	NetworkController(NetworkService networks) {
		this.networks = networks;
	}

	@Operation(summary = "Ver mi red",
			description = "Da 404 si la empresa todavía no tiene una. Quién puede: operador, supervisor o "
				+ "administrador.")
	@GetMapping
	NetworkResponse find(@AuthenticationPrincipal SignedInUser user) {
		return NetworkResponse.of(networks.find(user));
	}

	@Operation(summary = "Crear mi red",
			description = "Una por empresa. Errores propios: COMPANY_DOES_NOT_SELL y COMPANY_SUSPENDED (403), "
				+ "NETWORK_EXISTS (409) y BUSY (503). Quién puede: administrador de una empresa que vende a otras.")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	NetworkResponse create(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody CreateNetworkRequest request) {
		return NetworkResponse.of(networks.create(user, request));
	}

	@Operation(summary = "Listar miembros",
			description = "Las empresas de mi red y su estado. Quién puede: operador, supervisor o administrador.")
	@FixedOrder
	@GetMapping("/members")
	PagedModel<NetworkMemberResponse> members(@AuthenticationPrincipal SignedInUser user, MemberFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(networks.members(user, filter, page));
	}

	@Operation(summary = "Invitar una empresa",
			description = "Queda como invitada hasta que responda. Errores propios: COMPANY_DOES_NOT_SELL y "
				+ "COMPANY_SUSPENDED (403), ALREADY_INVITED (409) y BUSY (503). Quién puede: administrador de una "
				+ "empresa que vende a otras.")
	@PostMapping("/members")
	@ResponseStatus(HttpStatus.CREATED)
	NetworkMemberResponse invite(@AuthenticationPrincipal SignedInUser user,
			@Valid @RequestBody InviteMemberRequest request) {
		return networks.invite(user, request);
	}

	@Operation(summary = "Cancelar una invitación o sacar un miembro",
			description = "status es el estado que se vio: INVITED para cancelar, ACTIVE para sacar. Quién puede: "
				+ "administrador.")
	@DeleteMapping("/members/{companyId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void remove(@AuthenticationPrincipal SignedInUser user, @PathVariable Long companyId,
			@Valid RemoveMemberRequest request) {
		networks.remove(user, companyId, request.status());
	}

}
