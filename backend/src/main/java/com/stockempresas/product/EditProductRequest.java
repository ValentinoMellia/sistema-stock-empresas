package com.stockempresas.product;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.hibernate.validator.constraints.Mod10Check;

import com.stockempresas.shared.PlainText;

/** The version is the one the screen showed: it tells if someone else saved first. */
record EditProductRequest(
		@NotBlank(message = "Falta el código") @Size(max = 40, message = "Puede tener hasta 40 caracteres") @PlainText String code,
		@NotBlank(message = "Falta el nombre") @Size(max = 160, message = "Puede tener hasta 160 caracteres") @PlainText String name,
		@NotBlank(message = "Falta el código de barras")
		@Pattern(regexp = "[0-9]{8}|[0-9]{12,14}", message = "Tiene que tener 8, 12, 13 o 14 números")
		@Mod10Check(message = "El último número no coincide con los demás") String barcode,
		@NotNull(message = "Falta la versión") Long version) {

	/** A blank barcode counts as missing, as when creating. */
	EditProductRequest {
		code = code == null ? null : code.strip();
		name = name == null ? null : name.strip();
		barcode = barcode == null || barcode.isBlank() ? null : barcode.strip();
	}

}
