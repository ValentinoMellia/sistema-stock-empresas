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

import com.stockempresas.shared.PageQuery;

@RestController
@RequestMapping("/api/v1/invitations")
class InvitationController {

	private final InvitationService invitations;

	InvitationController(InvitationService invitations) {
		this.invitations = invitations;
	}

	@GetMapping
	PagedModel<InvitationResponse> list(@AuthenticationPrincipal SignedInUser user, @Valid PageQuery page) {
		return new PagedModel<>(invitations.list(user, page).map(InvitationResponse::of));
	}

	/** The answer does not tell if the email already has an account. */
	@PostMapping
	@ResponseStatus(HttpStatus.ACCEPTED)
	void invite(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody InvitationRequest request) {
		invitations.invite(user, request);
	}

	/** Open to anyone who has the token. */
	@PostMapping("/check")
	InvitationCheckResponse check(@Valid @RequestBody InvitationCheckRequest request) {
		return InvitationCheckResponse.of(invitations.check(request.token()));
	}

	/** Open to anyone who has the token. It does not sign in. */
	@PostMapping("/accept")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void accept(@Valid @RequestBody AcceptInvitationRequest request) {
		invitations.accept(request);
	}

}
