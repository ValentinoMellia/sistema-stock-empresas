package com.stockempresas.account;

import com.stockempresas.shared.InvalidFieldException;

/**
 * Any type and not boolean and String: Jackson would also take "true" or 1 as true, and 123 as a password. And
 * the password only matters to turn it off.
 */
record TwoFactorRequest(Object enabled, Object password) {

	boolean turnsOn() {
		if (enabled instanceof Boolean value) {
			return value;
		}
		throw new InvalidFieldException("enabled", "Tiene que ser verdadero o falso");
	}

	String requiredPassword() {
		if (password instanceof String text && !text.isBlank()) {
			return text;
		}
		throw new InvalidFieldException("password", "Falta la contraseña");
	}

	/** Spring MVC writes the request in its debug log. */
	@Override
	public String toString() {
		return "TwoFactorRequest[hidden]";
	}

}
