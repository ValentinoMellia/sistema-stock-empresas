package com.stockempresas.shared;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.ElementType.RECORD_COMPONENT;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.ReportAsSingleViolation;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Pattern.Flag;

/**
 * A text of one line, without hidden characters: they would make a repeated name look new, or show
 * it backwards. PostgreSQL cannot store the null character either.
 * An emoji joined with U+200D is refused too: an accepted cost. Null and empty texts are valid
 * here: @NotBlank says that they are missing.
 */
// Whole categories: control, format, lone surrogates, and line and paragraph separators.
@Pattern(regexp = "[^\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]*+")
// Invisible ones that Unicode puts in other categories. U+FE0F is allowed: simple emojis use it.
@Pattern(regexp = "[^\\x{34F}\\x{115F}\\x{1160}\\x{17B4}\\x{17B5}\\x{180B}-\\x{180F}\\x{2065}\\x{2800}\\x{3164}"
		+ "\\x{FE00}-\\x{FE0E}\\x{FFA0}\\x{FFF0}-\\x{FFF8}\\x{FFFE}\\x{FFFF}\\x{E0000}-\\x{E0FFF}]*+")
// Something besides spaces and marks, which need a letter to be seen.
@Pattern(regexp = "|[\\p{Z}\\p{M}]*+[^\\p{Z}\\p{M}].*+", flags = Flag.DOTALL)
@ReportAsSingleViolation
@Constraint(validatedBy = {})
@Target({ FIELD, PARAMETER, RECORD_COMPONENT })
@Retention(RUNTIME)
public @interface PlainText {

	String message() default "Solo puede tener texto visible, en una sola línea";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}
