package com.stockempresas.network;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.stockempresas.shared.PlainText;

record CreateNetworkRequest(
		@NotBlank(message = "Falta el nombre") @Size(max = 120, message = "Puede tener hasta 120 caracteres") @PlainText String name) {

	CreateNetworkRequest {
		name = name == null ? null : name.strip();
	}

}
