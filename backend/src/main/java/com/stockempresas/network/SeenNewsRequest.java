package com.stockempresas.network;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** The greatest id of the notices that the person had in front of them. */
record SeenNewsRequest(
		@NotNull(message = "Falta el último aviso visto") @Min(value = 0, message = "Tiene que ser cero o más") Long lastSeenId) {
}
