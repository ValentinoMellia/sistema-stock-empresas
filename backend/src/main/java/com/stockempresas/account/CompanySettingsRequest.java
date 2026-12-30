package com.stockempresas.account;

import jakarta.validation.constraints.NotNull;

/** The three always travel together. One does not decide the others. */
record CompanySettingsRequest(
		@NotNull(message = "Falta el tipo de empresa") CompanyType type,
		@NotNull(message = "Falta decir si vende a otras empresas") Boolean sellsToCompanies,
		@NotNull(message = "Falta decir si lleva la mercadería") Boolean delivers) {

}
