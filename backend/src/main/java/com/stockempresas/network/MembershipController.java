package com.stockempresas.network;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.PageQuery;

/** The networks of other companies where the company of the session was invited or is. */
@RestController
@RequestMapping("/api/v1/memberships")
class MembershipController {

	private final NetworkService networks;

	MembershipController(NetworkService networks) {
		this.networks = networks;
	}

	@GetMapping
	PagedModel<MembershipResponse> list(@AuthenticationPrincipal SignedInUser user, MemberFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(networks.memberships(user, filter, page));
	}

}
