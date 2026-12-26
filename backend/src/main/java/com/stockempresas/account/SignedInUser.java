package com.stockempresas.account;

/** Who is making the request. It is the principal of Spring Security, so every module can ask for it. */
public record SignedInUser(Long id, String name, Role role, Long companyId, String companyName,
		boolean sellsToCompanies) {
}
