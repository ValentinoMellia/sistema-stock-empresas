package com.stockempresas.network;

import jakarta.validation.constraints.NotNull;

/** The status that the person saw. It is a parameter of the address. */
record RemoveMemberRequest(@NotNull(message = "Falta el estado") MemberStatus status) {
}
