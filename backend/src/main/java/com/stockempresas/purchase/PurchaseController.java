package com.stockempresas.purchase;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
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
import com.stockempresas.shipment.ShipmentDispatch;
import com.stockempresas.shipment.ShipmentResponse;

/**
 * The purchases, for the company that buys and the one that sells. Every change answers with the purchase read again,
 * after its transaction, so the screen gets the new version and actions. Sending goes through PurchaseSending and
 * dispatching through ShipmentDispatch, because either one may have to answer what a repeated key already did.
 */
@Tag(name = "Pedidos",
		description = "Lo que una empresa le pide a otra. Se manda (SENT, «mandado»). Quien vende lo acepta (ACCEPTED, "
				+ "«aceptado»), lo rechaza (REJECTED) o lo ajusta (ADJUSTED, «ajustado»), y quien compra confirma el "
				+ "ajuste. Aceptado, quien vende lo despacha (DISPATCHED) o lo pone en espera (ON_HOLD, «en "
				+ "espera»), y "
				+ "quien compra lo modifica y lo manda de nuevo. Antes de salir, cualquiera de las dos lo puede "
				+ "cancelar (CANCELLED).")
@RestController
@RequestMapping("/api/v1/purchases")
class PurchaseController {

	private final PurchaseSending purchases;

	private final PurchaseService service;

	private final PurchaseQueryService queries;

	private final ShipmentDispatch shipments;

	PurchaseController(PurchaseSending purchases, PurchaseService service, PurchaseQueryService queries,
			ShipmentDispatch shipments) {
		this.purchases = purchases;
		this.service = service;
		this.queries = queries;
		this.shipments = shipments;
	}

	@Operation(summary = "Listar pedidos",
			description = "Los que mi empresa compró o le pidieron, del más nuevo al más viejo si no se pide "
				+ "otro orden. "
				+ "Se filtra por lado, estado y el nombre de la otra empresa o el número. "
				+ "Quién puede: operador, supervisor o administrador.")
	@GetMapping
	PagedModel<PurchaseSummary> list(@AuthenticationPrincipal SignedInUser user, @Valid PurchaseFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(queries.list(user, filter, page));
	}

	@Operation(summary = "Ver un pedido",
			description = "Sus renglones, su historia y la de su envío, y en actions qué puede hacer mi empresa ahora. "
				+ "El stock de cada producto solo lo ve quien vende. Si mi empresa no es una de las dos, 404. "
				+ "Quién puede: operador, supervisor o administrador.")
	@GetMapping("/{id}")
	PurchaseDetail find(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id) {
		return queries.find(user, id);
	}

	@Operation(summary = "Mandar un pedido",
			description = "Deja el pedido «mandado», a la espera de quien vende: todavía no se reserva nada. "
				+ "Hasta 100 renglones, un producto por renglón, con el precio que se vio. "
				+ "Errores propios: PRICE_CHANGED y PRODUCT_UNAVAILABLE (409), KEY_REUSED (422) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que compra.")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	PurchaseDetail send(@AuthenticationPrincipal SignedInUser user, @RequestHeader(IdempotencyKey.HEADER) String key,
			@Validated(PurchaseRequest.InOrder.class) @RequestBody PurchaseRequest request) {
		return purchases.send(user, request.key(key, user.id()), request);
	}

	@Operation(summary = "Modificar un pedido",
			description = "Reemplaza todos los renglones, hasta 100, con los precios de hoy, y lo deja "
				+ "«mandado» de nuevo. "
				+ "Desde «mandado» o «en espera». "
				+ "Errores propios: PRICE_CHANGED, PRODUCT_UNAVAILABLE, VERSION_CONFLICT, INVALID_STATUS y "
				+ "OTHER_COMPANY_SUSPENDED (409) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que compra.")
	@PutMapping("/{id}/lines")
	PurchaseDetail modify(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Validated(PurchaseRequest.InOrder.class) @RequestBody ModifyRequest request) {
		service.modify(user, id, request);
		return queries.find(user, id);
	}

	/** Answers with the purchase read again, once everything is confirmed. The other answers do the same. */
	@Operation(summary = "Aceptar un pedido",
			description = "Lo toma tal como se pidió y reserva las unidades, todo o nada: queda «aceptado». "
				+ "Desde «mandado». "
				+ "Errores propios: COMPANY_DOES_NOT_SELL (403), NOT_ENOUGH_STOCK, VERSION_CONFLICT, INVALID_STATUS y "
				+ "OTHER_COMPANY_SUSPENDED (409) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que vende.")
	@PostMapping("/{id}/accept")
	PurchaseDetail accept(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody SeenVersionRequest request) {
		service.accept(user, id, request);
		return queries.find(user, id);
	}

	@Operation(summary = "Rechazar un pedido",
			description = "Quien vende no lo toma, y dice por qué. Es definitivo. Desde «mandado». "
				+ "Errores propios: COMPANY_DOES_NOT_SELL (403), VERSION_CONFLICT, INVALID_STATUS y "
				+ "OTHER_COMPANY_SUSPENDED (409) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que vende.")
	@PostMapping("/{id}/reject")
	PurchaseDetail reject(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ReasonRequest request) {
		service.reject(user, id, request);
		return queries.find(user, id);
	}

	@Operation(summary = "Ajustar un pedido",
			description = "Ofrece menos de lo pedido y lo reserva: queda «ajustado» hasta que lo confirme quien "
				+ "compra. Lleva todos "
				+ "los productos del pedido; todos en cero es un 400, porque eso es rechazar. Desde «mandado». "
				+ "Errores propios: COMPANY_DOES_NOT_SELL (403), NOT_ENOUGH_STOCK, VERSION_CONFLICT, INVALID_STATUS y "
				+ "OTHER_COMPANY_SUSPENDED (409) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que vende.")
	@PostMapping("/{id}/adjust")
	PurchaseDetail adjust(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Validated(PurchaseRequest.InOrder.class) @RequestBody AdjustRequest request) {
		service.adjust(user, id, request);
		return queries.find(user, id);
	}

	@Operation(summary = "Confirmar un ajuste",
			description = "Quien compra está de acuerdo con lo ofrecido, que ya estaba reservado: queda «aceptado». "
				+ "Desde «ajustado». "
				+ "Errores propios: VERSION_CONFLICT, INVALID_STATUS y OTHER_COMPANY_SUSPENDED (409) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que compra.")
	@PostMapping("/{id}/confirm-adjustment")
	PurchaseDetail confirmAdjustment(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody SeenVersionRequest request) {
		service.confirmAdjustment(user, id, request);
		return queries.find(user, id);
	}

	@Operation(summary = "Cancelar un pedido",
			description = "Se deja sin efecto antes de que salga, con un motivo, y libera lo reservado. Es definitivo. "
				+ "Desde «mandado», «ajustado», «aceptado» o «en espera». "
				+ "Errores propios: VERSION_CONFLICT, INVALID_STATUS y OTHER_COMPANY_SUSPENDED (409) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que compra o de la que vende.")
	@PostMapping("/{id}/cancel")
	PurchaseDetail cancel(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ReasonRequest request) {
		service.cancel(user, id, request);
		return queries.find(user, id);
	}

	@Operation(summary = "Poner un pedido en espera",
			description = "Quien vende lo frena para que quien compra lo corrija, y libera lo reservado: queda "
				+ "«en espera». El motivo "
				+ "es opcional. Desde «aceptado». "
				+ "Errores propios: COMPANY_DOES_NOT_SELL (403), VERSION_CONFLICT, INVALID_STATUS y "
				+ "OTHER_COMPANY_SUSPENDED (409) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que vende.")
	@PostMapping("/{id}/hold")
	PurchaseDetail hold(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody HoldRequest request) {
		service.hold(user, id, request);
		return queries.find(user, id);
	}

	/**
	 * Answers with the shipment, as a dispatch without a purchase. The version is not part of the key: a purchase
	 * leaves only once, whatever the screen was showing.
	 */
	@Operation(summary = "Despachar un pedido",
			description = "Manda lo aceptado, sin cargar nada de nuevo: crea el envío, lo responde y saca esas "
				+ "unidades del stock. "
				+ "El pedido queda «despachado» y sigue como envío. Desde «aceptado». "
				+ "Errores propios: COMPANY_DOES_NOT_SELL (403), BARCODE_REQUIRED, VERSION_CONFLICT, INVALID_STATUS y "
				+ "OTHER_COMPANY_SUSPENDED (409), KEY_REUSED (422) y BUSY (503). "
				+ "Quién puede: operador, supervisor o administrador de la empresa que vende.")
	@PostMapping("/{id}/dispatch")
	@ResponseStatus(HttpStatus.CREATED)
	ShipmentResponse dispatch(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@RequestHeader(IdempotencyKey.HEADER) String key, @Valid @RequestBody SeenVersionRequest request) {
		var idempotencyKey = IdempotencyKey.of(key, "DISPATCH_PURCHASE", id, user.id());
		return shipments.once(user, idempotencyKey, () -> service.dispatch(user, id, idempotencyKey, request));
	}

}
