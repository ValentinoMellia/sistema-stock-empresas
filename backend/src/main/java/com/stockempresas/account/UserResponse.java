package com.stockempresas.account;

/** What the company sees of each person. The phone, the hash and the failed attempts never leave the server. */
record UserResponse(Long id, String name, String email, Role role, boolean active) {

	static UserResponse of(AppUser user) {
		return new UserResponse(user.id(), user.name(), user.email(), user.role(), user.active());
	}

}
