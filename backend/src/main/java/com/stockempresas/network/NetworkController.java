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

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.PageQuery;

@RestController
@RequestMapping("/api/v1/network")
class NetworkController {

	private final NetworkService networks;

	NetworkController(NetworkService networks) {
		this.networks = networks;
	}

	@GetMapping
	NetworkResponse find(@AuthenticationPrincipal SignedInUser user) {
		return NetworkResponse.of(networks.find(user));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	NetworkResponse create(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody CreateNetworkRequest request) {
		return NetworkResponse.of(networks.create(user, request));
	}

	@GetMapping("/members")
	PagedModel<NetworkMemberResponse> members(@AuthenticationPrincipal SignedInUser user, MemberFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(networks.members(user, filter, page));
	}

	@PostMapping("/members")
	@ResponseStatus(HttpStatus.CREATED)
	NetworkMemberResponse invite(@AuthenticationPrincipal SignedInUser user,
			@Valid @RequestBody InviteMemberRequest request) {
		return networks.invite(user, request);
	}

	@DeleteMapping("/members/{companyId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void remove(@AuthenticationPrincipal SignedInUser user, @PathVariable Long companyId,
			@Valid RemoveMemberRequest request) {
		networks.remove(user, companyId, request.status());
	}

}
