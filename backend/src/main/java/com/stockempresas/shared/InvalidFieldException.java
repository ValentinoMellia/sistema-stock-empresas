package com.stockempresas.shared;

/** A 400 that names the field, for what Bean Validation cannot check. The message is shown to people. */
public class InvalidFieldException extends RuntimeException {

	private final String field;

	public InvalidFieldException(String field, String message) {
		super(message);
		this.field = field;
	}

	String field() {
		return field;
	}

}
