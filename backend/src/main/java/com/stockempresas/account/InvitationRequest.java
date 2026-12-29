package com.stockempresas.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.stockempresas.shared.PlainEmail;

/** The role is a text for the same reason as in ChangeRoleRequest. */
record InvitationRequest(@NotBlank(message = "Falta el mail") @PlainEmail String email,
		@NotNull(message = "Falta el rol") @Pattern(regexp = "ADMIN|SUPERVISOR|OPERATOR",
				message = "Tiene que ser administrador, supervisor u operador") String role) {

	InvitationRequest {
		email = RegistrationRequest.cleanEmail(email);
	}

	Role newRole() {
		return Role.valueOf(role);
	}

	/** Spring MVC writes the request in its debug log. */
	@Override
	public String toString() {
		return "InvitationRequest[hidden]";
	}

}
