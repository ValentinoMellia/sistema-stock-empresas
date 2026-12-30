package com.stockempresas.shared;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;

import org.apache.tomcat.util.http.InvalidParameterException;
import org.hibernate.TransactionException;
import org.hibernate.exception.LockAcquisitionException;
import org.hibernate.exception.LockTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import tools.jackson.core.JacksonException;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.databind.DatabindException;

/**
 * The only place that builds an error response. The base class already recognizes the
 * errors of Spring MVC; the security filters send theirs here too (see SecurityConfig).
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	/** How PostgreSQL names a deadlock. */
	private static final String DEADLOCK = "40P01";

	private static final String INVALID_VALUE = "El valor no es válido.";

	// Optional: a test of the web layer alone starts without tracing.
	private final ObjectProvider<Tracer> tracer;

	ApiExceptionHandler(ObjectProvider<Tracer> tracer) {
		this.tracer = tracer;
	}

	/**
	 * The parameters of a list are records, so only their constructor reads the address. Without this, Spring
	 * would also look for a part inside a field, such as "sort.x", and fail with a 500. Now it is ignored.
	 */
	@InitBinder
	void bindOnlyWithTheConstructor(WebDataBinder binder) {
		binder.setDeclarativeBinding(true);
	}

	@ExceptionHandler(BusinessException.class)
	ResponseEntity<Object> business(BusinessException ex, WebRequest request) {
		ProblemDetail problem = problem(ex.code(), ex.code().status(), ex.getMessage(), ex.data());
		HttpHeaders headers = new HttpHeaders();
		if (ex instanceof TooManyRequestsException tooMany) {
			headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(tooMany.retryAfterSeconds()));
		}
		return send(ex, problem, headers, request);
	}

	@ExceptionHandler(InvalidFieldException.class)
	ResponseEntity<Object> invalidField(InvalidFieldException ex, WebRequest request) {
		return send(ex, wrongFields(HttpStatus.BAD_REQUEST, List.of(new WrongField(ex.field(), ex.getMessage()))),
				new HttpHeaders(), request);
	}

	@ExceptionHandler(AuthenticationException.class)
	ResponseEntity<Object> notSignedIn(AuthenticationException ex, WebRequest request) {
		return send(ex, ErrorCode.SESSION_REQUIRED, request);
	}

	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<Object> notAllowed(AccessDeniedException ex, WebRequest request) {
		return send(ex, ErrorCode.NOT_ALLOWED, request);
	}

	@ExceptionHandler(CsrfException.class)
	ResponseEntity<Object> invalidCsrf(CsrfException ex, WebRequest request) {
		return send(ex, ErrorCode.INVALID_CSRF, request);
	}

	@ExceptionHandler(RequestRejectedException.class)
	ResponseEntity<Object> rejectedByTheFirewall(RequestRejectedException ex, WebRequest request) {
		return send(ex, ErrorCode.VALIDATION_ERROR, request);
	}

	// Tomcat throws it when the parameters cannot be read, such as "%ZZ". Its message repeats what was sent.
	@ExceptionHandler(InvalidParameterException.class)
	ResponseEntity<Object> unreadableParameters(InvalidParameterException ex, WebRequest request) {
		return send(ex, ErrorCode.VALIDATION_ERROR, request);
	}

	/**
	 * The wait for a row ended (see ProductRepository), or PostgreSQL stopped one of two operations that waited for
	 * each other. Nothing was saved, so trying again is enough. The other lock failures are ours.
	 */
	@ExceptionHandler(CannotAcquireLockException.class)
	ResponseEntity<Object> lockFailure(CannotAcquireLockException ex, WebRequest request) {
		if (ex.getCause() instanceof LockAcquisitionException cause && DEADLOCK.equals(cause.getSQLState())) {
			ResponseEntity<Object> answer = send(ex, ErrorCode.BUSY, request);
			// A deadlock is not a normal wait: many of them would mean that an operation locks in another order.
			log.warn("Deadlock. traceId={}", ((ProblemDetail) answer.getBody()).getProperties().get("traceId"));
			return answer;
		}
		return send(ex, ex.getCause() instanceof LockTimeoutException ? ErrorCode.BUSY : ErrorCode.UNEXPECTED_ERROR, request);
	}

	/** The operation went over its limit (see ShipmentService): while waiting, or between two statements. */
	@ExceptionHandler({ QueryTimeoutException.class, TransactionTimedOutException.class })
	ResponseEntity<Object> outOfTime(Exception ex, WebRequest request) {
		return send(ex, ErrorCode.BUSY, request);
	}

	/** The same limit, when Hibernate finds it while it writes. It has no exception of its own, only this message. */
	@ExceptionHandler(JpaSystemException.class)
	ResponseEntity<Object> persistenceFailure(JpaSystemException ex, WebRequest request) {
		boolean outOfTime = ex.getCause() instanceof TransactionException cause
				&& "Transaction timeout expired".equals(cause.getMessage());
		return send(ex, outOfTime ? ErrorCode.BUSY : ErrorCode.UNEXPECTED_ERROR, request);
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<Object> unexpected(Exception ex, WebRequest request) {
		return send(ex, ErrorCode.UNEXPECTED_ERROR, request);
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		ProblemDetail problem = wrongFields(status, ex.getBindingResult().getFieldErrors().stream()
			.map(error -> new WrongField(error.getField(), messageFor(error)))
			.toList());
		return send(ex, problem, headers, request);
	}

	/** A parameter of the address or a header, such as "abc" where a number goes. */
	@Override
	protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		return sendWrongField(ex, ex.getPropertyName(), INVALID_VALUE, headers, status, request);
	}

	@Override
	protected ResponseEntity<Object> handleServletRequestBindingException(ServletRequestBindingException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		String header = ex instanceof MissingRequestHeaderException missing ? missing.getHeaderName() : null;
		return sendWrongField(ex, header, "Falta este dato.", headers, status, request);
	}

	/** Names the field of the JSON whose value has another type. Broken JSON has no field to name. */
	@Override
	protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		// InputCoercionException is a number that does not fit, such as 99999999999.
		String field = ex.getCause() instanceof JacksonException wrong && !wrong.getPath().isEmpty()
				&& (wrong instanceof DatabindException || wrong instanceof InputCoercionException)
						? fieldName(wrong.getPath()) : null;
		return sendWrongField(ex, field, INVALID_VALUE, headers, status, request);
	}

	/** The whole path, written as Bean Validation does: "company.type" or "lines[0].quantity". */
	private String fieldName(List<JacksonException.Reference> path) {
		StringBuilder name = new StringBuilder();
		for (var step : path) {
			if (step.getPropertyName() == null) {
				name.append("[").append(step.getIndex()).append("]");
			}
			else {
				name.append(name.isEmpty() ? "" : ".").append(step.getPropertyName());
			}
		}
		return name.toString();
	}

	private ResponseEntity<Object> sendWrongField(Exception ex, String field, String message, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		if (field == null) {
			return handleExceptionInternal(ex, null, headers, status, request);
		}
		return send(ex, wrongFields(status, List.of(new WrongField(field, message))), headers, request);
	}

	private ProblemDetail wrongFields(HttpStatusCode status, List<WrongField> errors) {
		ProblemDetail problem = problem(ErrorCode.VALIDATION_ERROR, status, ErrorCode.VALIDATION_ERROR.detail(), null);
		problem.setProperty("errors", errors);
		return problem;
	}

	// When a value cannot be converted, the message of Spring names Java types and repeats the value.
	private String messageFor(FieldError error) {
		return error.isBindingFailure() ? INVALID_VALUE : error.getDefaultMessage();
	}

	// Every other error of Spring MVC ends here. Its own body is in English and may carry
	// internal detail, so it is replaced.
	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		ErrorCode code = switch (status.value()) {
			case 400 -> ErrorCode.VALIDATION_ERROR;
			case 404 -> ErrorCode.NOT_FOUND;
			default -> ErrorCode.UNEXPECTED_ERROR;
		};
		return send(ex, problem(code, status, code.detail(), null), headers, request);
	}

	private ResponseEntity<Object> send(Exception ex, ErrorCode code, WebRequest request) {
		return send(ex, problem(code, code.status(), code.detail(), null), new HttpHeaders(), request);
	}

	private ResponseEntity<Object> send(Exception ex, ProblemDetail problem, HttpHeaders headers,
			WebRequest request) {
		problem.setInstance(instanceOf(request));
		// Only our failures are logged: expected errors, also a busy product, would fill the log with stack traces.
		HttpStatusCode status = HttpStatusCode.valueOf(problem.getStatus());
		if (status.is5xxServerError() && !ErrorCode.BUSY.name().equals(problem.getProperties().get("code"))) {
			log.error("Request failed. traceId={}", problem.getProperties().get("traceId"), ex);
		}
		return super.handleExceptionInternal(ex, problem, headers, status, request);
	}

	private ProblemDetail problem(ErrorCode code, HttpStatusCode status, String detail, Object data) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setType(URI.create("about:blank"));
		problem.setProperty("code", code.name());
		problem.setProperty("traceId", traceId());
		problem.setProperty("data", data);
		if (status.value() == HttpStatus.BAD_REQUEST.value()) {
			problem.setProperty("errors", List.of());
		}
		return problem;
	}

	// Paths such as "//" are not a valid URI, and failing here would leave the response empty.
	private URI instanceOf(WebRequest request) {
		try {
			return URI.create(((ServletWebRequest) request).getRequest().getRequestURI());
		}
		catch (IllegalArgumentException ex) {
			return URI.create("/");
		}
	}

	/**
	 * The number of the trace of this request, the same one the log lines carry. Without a trace, such as in a
	 * test of the web layer alone, a new one, so that there is always a number to ask for.
	 */
	private String traceId() {
		Tracer current = tracer.getIfAvailable();
		Span span = current == null ? null : current.currentSpan();
		return span == null || span.context().traceId().isEmpty()
				? UUID.randomUUID().toString().replace("-", "") : span.context().traceId();
	}

	private record WrongField(String field, String message) {
	}

}
