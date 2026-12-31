package com.stockempresas.shipment;

import jakarta.validation.constraints.NotNull;

/** The sender agrees with what was counted. The version is the one the screen showed, so it is that same count. */
record AcceptDifferenceRequest(@NotNull(message = "Falta la versión") Long version) {
}
