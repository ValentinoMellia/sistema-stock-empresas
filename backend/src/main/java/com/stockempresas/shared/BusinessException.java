package com.stockempresas.shared;

/** A rule of the business said no. The detail is shown to people, so it must be safe. */
public class BusinessException extends RuntimeException {

	private final ErrorCode code;
	private final transient Object data;

	public BusinessException(ErrorCode code) {
		this(code, code.detail());
	}

	public BusinessException(ErrorCode code, String detail) {
		this(code, detail, null);
	}

	public BusinessException(ErrorCode code, String detail, Object data) {
		super(detail);
		this.code = code;
		this.data = data;
	}

	public ErrorCode code() {
		return code;
	}

	public Object data() {
		return data;
	}

}
