package com.stockempresas.product;

import jakarta.validation.constraints.NotNull;

record ChangePublicationRequest(
		@NotNull(message = "Falta decir si se publica") Boolean published,
		@NotNull(message = "Falta la versión") Long version) {

}
