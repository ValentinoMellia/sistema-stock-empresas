package com.stockempresas.account;

import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.hibernate.validator.constraints.Mod11Check;

import com.stockempresas.shared.PlainEmail;
import com.stockempresas.shared.PlainText;

/** Two objects, because the company and the person both have a name. */
record RegistrationRequest(
		@NotNull(message = "Faltan los datos de la empresa") @Valid NewCompany company,
		@NotNull(message = "Faltan los datos de la persona") @Valid NewPerson person) {

	record NewCompany(
			@NotBlank(message = "Falta el nombre") @Size(max = 120, message = "Puede tener hasta 120 caracteres")
			@PlainText String name,
			@NotNull(message = "Falta el CUIT") @Pattern(regexp = "[0-9]{11}", message = "Tiene que tener 11 números")
			// Seven is where the multipliers of the CUIT start again from two.
			@Mod11Check(threshold = 7, message = "El último número no coincide con los demás") String cuit,
			@NotNull(message = "Falta el tipo de empresa") CompanyType type) {

		NewCompany {
			name = name == null ? null : name.strip();
			cuit = cuit == null || cuit.isBlank() ? null : cuit.strip();
		}

	}

	/** The password is stored as it was written, also with spaces at the ends. */
	record NewPerson(
			@NotBlank(message = "Falta el nombre") @Size(max = 120, message = "Puede tener hasta 120 caracteres")
			@PlainText String name,
			@NotBlank(message = "Falta el mail") @PlainEmail String email,
			@NotNull(message = "Falta el teléfono")
			@Pattern(regexp = "[+0-9][0-9]{7,19}",
					message = "Tiene que tener de 8 a 20 caracteres: números y, si querés, un + adelante") String phone,
			@NotBlank(message = "Falta la contraseña") @Size(min = 12, message = "Tiene que tener 12 caracteres o más")
			@FitsInBcrypt String password) {

		/** The table only stores emails in lowercase. */
		NewPerson {
			name = name == null ? null : name.strip();
			email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
			phone = phone == null || phone.isBlank() ? null : phone.strip();
		}

		/** Spring MVC writes the request in its debug log. */
		@Override
		public String toString() {
			return "NewPerson[hidden]";
		}

	}

	/** BCrypt only uses 72 bytes, and an accented letter takes two. */
	@Constraint(validatedBy = FitsInBcrypt.Rule.class)
	@Retention(RUNTIME)
	@interface FitsInBcrypt {

		String message() default "Es demasiado larga";

		Class<?>[] groups() default {};

		Class<? extends Payload>[] payload() default {};

		final class Rule implements ConstraintValidator<FitsInBcrypt, String> {

			@Override
			public boolean isValid(String password, ConstraintValidatorContext context) {
				return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
			}

		}

	}

}
