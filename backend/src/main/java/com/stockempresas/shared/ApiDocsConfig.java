package com.stockempresas.shared;

import java.util.List;
import java.util.Map;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.providers.ObjectMapperProvider;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.SessionAttribute;

import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.core.jackson.TypeNameResolver;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;

/**
 * What is true for every operation of the specification, written once. What springdoc can be told by a
 * property is in application.properties.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("springdoc.api-docs.enabled")
class ApiDocsConfig {

	private static final String PROBLEM = "Problem";

	/** The errors that any operation can answer, each with what it means. */
	private static final Map<HttpStatus, String> ERRORS = Map.of(HttpStatus.BAD_REQUEST, "Hay un dato mal o falta.",
			HttpStatus.UNAUTHORIZED,
			"Falta ingresar, venció la sesión o los datos de ingreso no sirven. También si, con la sesión abierta, la "
					+ "empresa quedó suspendida, el usuario desactivado o cambió la contraseña.",
			HttpStatus.FORBIDDEN,
			"No lo puede hacer quien llama. Puede quien dice «Quién puede» en la operación, con el mail confirmado "
					+ "y, si cambia algo, el encabezado CSRF. Al ingresar, también si la empresa está suspendida.",
			HttpStatus.NOT_FOUND, "No existe, o es de otra empresa.",
			HttpStatus.CONFLICT, "Choca con cómo está ahora.",
			HttpStatus.UNPROCESSABLE_CONTENT, "La misma Idempotency-Key con otro contenido.",
			HttpStatus.TOO_MANY_REQUESTS, "Demasiados pedidos: esperar lo que dice Retry-After.",
			HttpStatus.SERVICE_UNAVAILABLE, "No se pudo en este momento: probar de nuevo.");

	private static final String IDEMPOTENCY_KEY = """
			UUID que genera quien llama, uno por cada operación que quiere hacer. Si se repite el pedido con la misma \
			clave y lo mismo, devuelve lo ya creado, sin hacer la operación de nuevo. Con otro contenido: 422 KEY_REUSED. \
			Si falta o está mal escrita: 400.""";

	static {
		// What the session keeps is not something the caller sends.
		SpringDocUtils.getConfig()
			.addAnnotationsToIgnore(SessionAttribute.class)
			// default-flat-param-object also splits who signed in and what the session keeps, before the
			// annotation hides them. Of our own records, only what comes in the address is split.
			.addSimpleTypePredicateForParameterObject(type -> type.getName().startsWith("com.stockempresas.")
					&& !type.getSimpleName().matches(".*(Filter|Query|Request)"));
	}

	/**
	 * Schemas are named after the class, so the "Line" of each request and response would end up as one. A
	 * record declared inside another one carries the name of both.
	 */
	@Bean
	ModelResolver modelResolver(ObjectMapperProvider mappers) {
		var names = new TypeNameResolver() {
			@Override
			protected String getNameOfClass(Class<?> type) {
				Class<?> owner = type.getEnclosingClass();
				return owner != null && owner.isRecord() ? owner.getSimpleName() + type.getSimpleName()
						: super.getNameOfClass(type);
			}
		};
		return new ModelResolver(mappers.jsonMapper(), names).openapi31(mappers.isOpenapi31());
	}

	@Bean
	OpenApiCustomizer errorsAndIdempotencyKey() {
		return api -> {
			addProblemSchema(api);
			api.getPaths().values().forEach(path -> path.readOperations().forEach(operation -> {
				addErrors(operation);
				explainIdempotencyKey(operation);
			}));
		};
	}

	@Bean
	OperationCustomizer noSortWhereTheOrderIsFixed() {
		return (operation, handler) -> {
			if (handler.hasMethodAnnotation(FixedOrder.class)) {
				operation.getParameters().removeIf(parameter -> "sort".equals(parameter.getName()));
			}
			return operation;
		};
	}

	/** The body that ApiExceptionHandler builds. */
	private void addProblemSchema(OpenAPI api) {
		Schema<?> problem = typed("object").description("Todos los errores tienen esta forma.")
			.addProperty("type", typed("string"))
			.addProperty("title", typed("string"))
			.addProperty("status", typed("integer"))
			.addProperty("detail", typed("string").description("Qué pasó, para mostrarle a la persona."))
			.addProperty("instance", typed("string"))
			.addProperty("code", typed("string").description("Código fijo, como NOT_FOUND."))
			.addProperty("traceId", typed("string").description("Para buscar el problema en los registros y en las trazas."))
			.addProperty("data", typed("object").description("Lo necesario para seguir, o null."))
			.addProperty("errors", typed("array").description("Solo en el 400: qué campo está mal.")
				.items(typed("object").addProperty("field", typed("string")).addProperty("message", typed("string"))));
		api.getComponents().addSchemas(PROBLEM, problem);
	}

	private void addErrors(Operation operation) {
		var body = new Content().addMediaType(MediaType.APPLICATION_PROBLEM_JSON_VALUE,
				new io.swagger.v3.oas.models.media.MediaType()
					.schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM)));
		ERRORS.entrySet()
			.stream()
			// A map has no order, and the page lists the answers as they were added.
			.sorted(Map.Entry.comparingByKey())
			.forEach(error -> operation.getResponses()
				.addApiResponse(String.valueOf(error.getKey().value()),
						new ApiResponse().description(error.getValue()).content(body)));
	}

	private void explainIdempotencyKey(Operation operation) {
		List<Parameter> parameters = operation.getParameters();
		if (parameters == null) {
			return;
		}
		parameters.stream()
			.filter(parameter -> IdempotencyKey.HEADER.equals(parameter.getName()))
			.forEach(parameter -> parameter.description(IDEMPOTENCY_KEY)
				.schema(typed("string").format("uuid"))
				.example("7c1f0b52-6d0e-4d0b-9a55-0c9f5b1c2f11"));
	}

	/** OpenAPI 3.1 writes the list of types; 3.0 the single one. */
	private static Schema<Object> typed(String type) {
		var schema = new Schema<>();
		schema.addType(type);
		return schema.type(type);
	}

}
