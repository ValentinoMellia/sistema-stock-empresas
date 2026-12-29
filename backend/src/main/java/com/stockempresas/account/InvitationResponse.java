package com.stockempresas.account;

import java.time.Instant;

/** The same three fields for every email, also when it already has an account. */
record InvitationResponse(String email, Role role, Instant expiresAt) {

	static InvitationResponse of(UserInvitation invitation) {
		return new InvitationResponse(invitation.email(), invitation.role(), invitation.expiresAt());
	}

}
