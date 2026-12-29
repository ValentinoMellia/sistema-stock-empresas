package com.stockempresas.account;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.shared.PageQuery;

/**
 * How people join a company. The token travels in the body and not in the address, so it stays out of the logs.
 */
@Tag(name = "Invitaciones", description = "Cómo se suman empleados a la empresa.")
@RestController
@RequestMapping("/api/v1/invitations")
class InvitationController {

	private final InvitationService invitations;

	InvitationController(InvitationService invitations) {
		this.invitations = invitations;
	}

	@Operation(summary = "Listar invitaciones",
			description = "Las que todavía no se usaron, también las vencidas: mail, rol y vencimiento. Quién "
				+ "puede: administrador.")
	@GetMapping
	PagedModel<InvitationResponse> list(@AuthenticationPrincipal SignedInUser user, @Valid PageQuery page) {
		return new PagedModel<>(invitations.list(user, page).map(InvitationResponse::of));
	}

	/** The answer does not tell if the email already has an account. */
	@Operation(summary = "Invitar a una persona",
			description = "Manda el enlace por mail. Repetirla renueva el enlace. Quién puede: administrador.")
	@PostMapping
	@ResponseStatus(HttpStatus.ACCEPTED)
	void invite(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody InvitationRequest request) {
		invitations.invite(user, request);
	}

	/** Open to anyone who has the token. */
	@Operation(summary = "Ver una invitación",
			description = "Dice de qué empresa y para qué mail es el token. Quién puede: cualquiera que tenga el "
				+ "enlace, sin ingresar.")
	@PostMapping("/check")
	InvitationCheckResponse check(@Valid @RequestBody InvitationCheckRequest request) {
		return InvitationCheckResponse.of(invitations.check(request.token()));
	}

	/** Open to anyone who has the token. It does not sign in. */
	@Operation(summary = "Aceptar una invitación",
			description = "Crea la cuenta con los datos de la persona. No inicia sesión. Quién puede: cualquiera "
				+ "que tenga el enlace, sin ingresar.")
	@PostMapping("/accept")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void accept(@Valid @RequestBody AcceptInvitationRequest request) {
		invitations.accept(request);
	}

}
