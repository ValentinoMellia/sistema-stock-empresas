package com.stockempresas.product;

/**
 * What arrived in one line of a shipment, as the sender calls it. The barcode is null in the shipments from
 * before it was asked for.
 */
public record ReceivedItem(Long lineId, String name, String barcode, int quantity) {
}
