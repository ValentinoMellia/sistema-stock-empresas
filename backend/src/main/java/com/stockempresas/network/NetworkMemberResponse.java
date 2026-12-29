package com.stockempresas.network;

import com.stockempresas.account.CompanyType;

/** A row of the network, as its owner sees it. */
record NetworkMemberResponse(Long companyId, String company, CompanyType type, MemberStatus status) {
}
