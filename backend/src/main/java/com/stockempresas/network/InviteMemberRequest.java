package com.stockempresas.network;

import jakarta.validation.constraints.NotNull;

record InviteMemberRequest(@NotNull(message = "Falta la empresa") Long companyId) {
}
