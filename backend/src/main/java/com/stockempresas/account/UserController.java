package com.stockempresas.account;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.stockempresas.shared.PageQuery;

/** The people of the company of whoever asks. */
@RestController
@RequestMapping("/api/v1/users")
class UserController {

	private final UserService users;

	UserController(UserService users) {
		this.users = users;
	}

	@GetMapping
	PagedModel<UserResponse> list(@AuthenticationPrincipal SignedInUser user, @Valid PageQuery page) {
		return new PagedModel<>(users.list(user, page).map(UserResponse::of));
	}

	@PutMapping("/{id}/role")
	UserResponse changeRole(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ChangeRoleRequest request) {
		return UserResponse.of(users.changeRole(user, id, request.newRole()));
	}

	@PostMapping("/{id}/deactivate")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deactivate(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id) {
		users.deactivate(user, id);
	}

}
