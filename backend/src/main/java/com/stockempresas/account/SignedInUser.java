package com.stockempresas.account;

import java.time.Instant;
import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticatedPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/**
 * Who is making the request. It is the principal of Spring Security, so every module can ask for it. The session keeps
 * the date of the password it was opened with, to be closed when it changes.
 */
public record SignedInUser(Long id, String name, Role role, Long companyId, String companyName,
		boolean sellsToCompanies, boolean twoFactor, Instant passwordChangedAt) implements AuthenticatedPrincipal {

	/**
	 * The number of the person, not their name: that one is name(). It lets "shared" tell people apart without
	 * knowing this module.
	 */
	@Override
	public String getName() {
		return String.valueOf(id);
	}

	/**
	 * For what only a company that sells to others can do. It is about the company, so no role gives it. It says what was
	 * true when the request arrived: enough for an open purchase, which does not let the company stop selling. For the
	 * rest, use {@link CompanyService#requireSelling}.
	 */
	public void requireSelling() {
		if (!sellsToCompanies) {
			throw new BusinessException(ErrorCode.COMPANY_DOES_NOT_SELL);
		}
	}

	/** "ROLE_" is the prefix that hasRole expects. */
	Authentication authentication() {
		return UsernamePasswordAuthenticationToken.authenticated(this, null,
				List.of(new SimpleGrantedAuthority("ROLE_" + role)));
	}

}
