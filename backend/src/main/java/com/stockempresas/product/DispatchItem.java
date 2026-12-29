package com.stockempresas.product;

/** A product that another module asks to send, and how many units. */
public record DispatchItem(Long productId, int quantity) {
}
