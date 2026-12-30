package com.stockempresas.purchase;

import jakarta.validation.constraints.NotNull;

/** For the answers that say nothing else. The version is the one the screen showed, so it is that same purchase. */
record SeenVersionRequest(@NotNull(message = "Falta la versión") Long version) {
}
