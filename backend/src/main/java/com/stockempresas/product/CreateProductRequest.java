package com.stockempresas.product;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import org.hibernate.validator.constraints.Mod10Check;

import com.stockempresas.shared.PlainText;

record CreateProductRequest(
		@NotBlank(message = "Falta el código") @Size(max = 40, message = "Puede tener hasta 40 caracteres") @PlainText String code,
		@NotBlank(message = "Falta el nombre") @Size(max = 160, message = "Puede tener hasta 160 caracteres") @PlainText String name,
		@Pattern(regexp = "[0-9]{8}|[0-9]{12,14}", message = "Tiene que tener 8, 12, 13 o 14 números")
		@Mod10Check(message = "El último número no coincide con los demás") String barcode,
		@PositiveOrZero(message = "Tiene que ser cero o más")
		@Max(value = 1_000_000, message = "Puede ser hasta 1.000.000") Integer initialStock,
		@DecimalMin(value = "0.01", message = "Tiene que ser 0,01 o más")
		@DecimalMax(value = "9999999999.99", message = "Puede ser hasta 9.999.999.999,99")
		@Digits(integer = Integer.MAX_VALUE, fraction = 2, message = "Puede tener hasta dos decimales") BigDecimal price) {

	/** An empty barcode means none: stored as text, the second one would be a repeated barcode. */
	CreateProductRequest {
		code = code == null ? null : code.strip();
		name = name == null ? null : name.strip();
		barcode = barcode == null || barcode.isBlank() ? null : barcode.strip();
		initialStock = initialStock == null ? 0 : initialStock;
	}

}
