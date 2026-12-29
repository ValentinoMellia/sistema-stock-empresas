package com.stockempresas.account;

import jakarta.validation.constraints.NotBlank;

import com.stockempresas.account.RegistrationRequest.NewPassword;
import com.stockempresas.account.RegistrationRequest.PersonName;
import com.stockempresas.account.RegistrationRequest.PersonPhone;
import com.stockempresas.shared.PlainText;

/** The company, the email and the role come from the invitation. */
record AcceptInvitationRequest(@NotBlank(message = "Falta la invitación") String token,
		@PersonName @PlainText String name, @PersonPhone String phone, @NewPassword String password) {

	AcceptInvitationRequest {
		name = RegistrationRequest.cleanName(name);
		phone = RegistrationRequest.cleanPhone(phone);
	}

	/** Spring MVC writes the request in its debug log. */
	@Override
	public String toString() {
		return "AcceptInvitationRequest[hidden]";
	}

}
