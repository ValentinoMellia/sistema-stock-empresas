package com.stockempresas.network;

import java.time.Instant;

/** The network of another company, as the company that is in it sees it. */
record MembershipResponse(Long networkId, String network, String company, MemberStatus status, Instant since) {
}
