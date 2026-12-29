package com.stockempresas.account;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Text and not the enum: PLATFORM_ADMIN is also a Role, but nobody can receive it. */
record ChangeRoleRequest(
		@NotNull(message = "Falta el rol") @Pattern(regexp = "ADMIN|SUPERVISOR|OPERATOR",
				message = "Tiene que ser administrador, supervisor u operador") String role) {

	Role newRole() {
		return Role.valueOf(role);
	}

}
