package com.stockempresas.shipment;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.ReasonRequest;

/**
 * The shipments, for the company that sends and the one that receives. Each operation goes to who can run it: the
 * ones that may have to start again, to ShipmentDispatch or ShipmentCounting; the rest, to ShipmentService.
 */
@Tag(name = "Envíos", description = "La mercadería que una empresa le manda a otra, desde que sale hasta que se cierra.")
@RestController
@RequestMapping("/api/v1/shipments")
class ShipmentController {

	private final ShipmentDispatch shipments;

	private final ShipmentCounting counting;

	private final ShipmentService service;

	private final ShipmentQueryService queries;

	ShipmentController(ShipmentDispatch shipments, ShipmentCounting counting, ShipmentService service,
			ShipmentQueryService queries) {
		this.shipments = shipments;
		this.counting = counting;
		this.service = service;
		this.queries = queries;
	}

	@Operation(summary = "Listar envíos",
			description = "Los que mandó o le mandaron a mi empresa, del más nuevo al más viejo si no se pide otro orden. "
				+ "Se filtra por lado, estado y nombre de la otra empresa. "
				+ "Quién puede: operador, supervisor o administrador.")
	@GetMapping
	PagedModel<ShipmentSummary> list(@AuthenticationPrincipal SignedInUser user, @Valid ShipmentFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(queries.list(user, filter, page));
	}

	@Operation(summary = "Ver un envío",
			description = "Sus renglones, su historia y qué puede hacer mi empresa ahora; con esto se imprime el remito. "
				+ "Si mi empresa no es una de las dos, 404. Quién puede: operador, supervisor o administrador.")
	@GetMapping("/{id}")
	ShipmentDetail find(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id) {
		return queries.find(user, id);
	}

	@Operation(summary = "Despachar un envío",
			description = "Saca las unidades del stock disponible, todo o nada: hasta 100 renglones, un producto por renglón. "
				+ "Si el destino no existe o está suspendido, 404. "
				+ "Errores propios: COMPANY_DOES_NOT_SELL y COMPANY_SUSPENDED (403), NOT_ENOUGH_STOCK y "
				+ "BARCODE_REQUIRED (409), KEY_REUSED (422) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de una empresa que vende a otras.")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ShipmentResponse dispatch(@AuthenticationPrincipal SignedInUser user,
			@RequestHeader(IdempotencyKey.HEADER) String key,
			@Validated(DispatchRequest.InOrder.class) @RequestBody DispatchRequest request) {
		return shipments.dispatch(user, request.key(key, user.id()), request);
	}

	@Operation(summary = "Contar lo recibido",
			description = "Si coincide, entra en el stock de quien recibe; si falta algo, queda esperando a quien mandó. "
				+ "Van todos los renglones, una vez cada uno, y el motivo (reason) solo donde falta algo; si no, 400. "
				+ "Errores propios: VERSION_CONFLICT, INVALID_STATUS y OTHER_COMPANY_SUSPENDED (409) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que recibe.")
	@PostMapping("/{id}/count")
	ShipmentDetail count(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Validated(DispatchRequest.InOrder.class) @RequestBody CountRequest request) {
		return counting.count(user, id, request);
	}

	/** Answers with the shipment read again, once everything is confirmed. */
	@Operation(summary = "Rechazar un envío",
			description = "Quien recibe no acepta la mercadería, y todo vuelve al stock de quien mandó. Lleva un motivo. "
				+ "Errores propios: VERSION_CONFLICT, INVALID_STATUS, OTHER_COMPANY_SUSPENDED y OTHER_COMPANY_LIMIT (409) "
				+ "y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que recibe.")
	@PostMapping("/{id}/reject")
	ShipmentDetail reject(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ReasonRequest request) {
		service.reject(user, id, request);
		return queries.find(user, id);
	}

	@Operation(summary = "Aceptar una diferencia",
			description = "Quien mandó está de acuerdo con lo contado: eso entra en quien recibe y lo que falta vuelve. "
				+ "Errores propios: VERSION_CONFLICT, INVALID_STATUS, OTHER_COMPANY_SUSPENDED y OTHER_COMPANY_LIMIT (409) "
				+ "y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que mandó.")
	@PostMapping("/{id}/accept-difference")
	ShipmentDetail acceptDifference(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody AcceptDifferenceRequest request) {
		return counting.acceptDifference(user, id, request);
	}

	/** Answers as reject. */
	@Operation(summary = "Rechazar una diferencia",
			description = "Quien mandó no está de acuerdo con lo contado: no se mueve stock y quien recibe cuenta de nuevo. "
				+ "Errores propios: VERSION_CONFLICT, INVALID_STATUS y OTHER_COMPANY_SUSPENDED (409) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que mandó.")
	@PostMapping("/{id}/reject-difference")
	ShipmentDetail rejectDifference(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ReasonRequest request) {
		service.rejectDifference(user, id, request);
		return queries.find(user, id);
	}

}
