package com.stockempresas.network;

/** What the list of members is filtered by. A null or empty status does not filter. */
record MemberFilter(MemberStatus status) {
}
