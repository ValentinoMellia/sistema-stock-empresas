package com.stockempresas.shared;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.ElementType.RECORD_COMPONENT;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;
import java.util.regex.Pattern;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

/**
 * One mail address that the mailer can write to. The mailer and the requests share the rule: an
 * address accepted by one and refused by the other would leave an account that never gets its mail.
 * Null and empty texts are valid here: @NotBlank says that they are missing.
 */
@Constraint(validatedBy = PlainEmail.Rule.class)
@Target({ FIELD, PARAMETER, RECORD_COMPONENT })
@Retention(RUNTIME)
public @interface PlainEmail {

	String message() default "El mail no es válido";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	final class Rule implements ConstraintValidator<PlainEmail, String> {

		/**
		 * Visible ASCII without , : ; < > ( ) " \ so that one recipient is one person. Angus keeps a single
		 * byte of each other character, and the address parser takes lists, groups, names and comments.
		 */
		private static final Pattern PLAIN_ADDRESS = Pattern.compile("[\\x21-\\x7E&&[^,:;<>()\"\\\\]]{1,254}");

		@Override
		public boolean isValid(String address, ConstraintValidatorContext context) {
			return address == null || address.isEmpty() || accepts(address);
		}

		public static boolean isPlain(String address) {
			return address != null && PLAIN_ADDRESS.matcher(address).matches();
		}

		/** Plain, and with a domain. */
		public static boolean accepts(String address) {
			if (!isPlain(address)) {
				return false;
			}
			try {
				new InternetAddress(address).validate();
				return true;
			}
			catch (AddressException ex) {
				return false;
			}
		}

	}

}
