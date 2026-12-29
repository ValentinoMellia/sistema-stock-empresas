package com.stockempresas.account;

/** What the invited person sees before accepting: the name of the company and their own email. */
record InvitationCheckResponse(String company, String email) {

	static InvitationCheckResponse of(UserInvitation invitation) {
		return new InvitationCheckResponse(invitation.company().name(), invitation.email());
	}

}
