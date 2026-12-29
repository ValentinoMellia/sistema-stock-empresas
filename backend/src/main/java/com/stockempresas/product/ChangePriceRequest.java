package com.stockempresas.product;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/** The price stays as it arrived: giving two decimals to 1e999999999 before validating it would fill the memory. */
record ChangePriceRequest(
		@NotNull(message = "Falta el precio")
		@DecimalMin(value = "0.01", message = "Tiene que ser 0,01 o más")
		@DecimalMax(value = "9999999999.99", message = "Puede ser hasta 9.999.999.999,99")
		@Digits(integer = Integer.MAX_VALUE, fraction = 2, message = "Puede tener hasta dos decimales") BigDecimal price,
		@NotNull(message = "Falta la versión") Long version) {

}
