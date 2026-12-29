package com.stockempresas.account;

import jakarta.validation.constraints.NotBlank;

/** The token goes in the body and not in the address, which ends in the logs. */
record InvitationCheckRequest(@NotBlank(message = "Falta la invitación") String token) {

	/** Spring MVC writes the request in its debug log. */
	@Override
	public String toString() {
		return "InvitationCheckRequest[hidden]";
	}

}
