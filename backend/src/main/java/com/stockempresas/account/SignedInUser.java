package com.stockempresas.account;

import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticatedPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Who is making the request. It is the principal of Spring Security, so every module can ask for it. */
public record SignedInUser(Long id, String name, Role role, Long companyId, String companyName,
		boolean sellsToCompanies, boolean twoFactor) implements AuthenticatedPrincipal {

	/**
	 * The number of the person, not their name: that one is name(). It lets "shared" tell people apart without
	 * knowing this module.
	 */
	@Override
	public String getName() {
		return String.valueOf(id);
	}

	/** "ROLE_" is the prefix that hasRole expects. */
	Authentication authentication() {
		return UsernamePasswordAuthenticationToken.authenticated(this, null,
				List.of(new SimpleGrantedAuthority("ROLE_" + role)));
	}

}
