package com.stockempresas.account;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

/** All that the platform knows of a company: never its people, its contact or how much it moves. */
record PlatformCompanyResponse(Long id, String name, String cuit, CompanyType type, Instant createdAt,
		boolean suspended, @Schema(description = "Null si está activa.") String suspensionReason) {

	static PlatformCompanyResponse of(Company company) {
		return new PlatformCompanyResponse(company.id(), company.name(), company.cuit(), company.type(),
				company.createdAt(), company.suspended(), company.suspensionReason());
	}

}
