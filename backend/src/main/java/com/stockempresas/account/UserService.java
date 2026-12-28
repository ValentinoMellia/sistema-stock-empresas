package com.stockempresas.account;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PageRequestFactory;

/** The company and the person who asks always come from the session, never from the screen. */
@Service
class UserService {

	private static final PageRequestFactory PAGES = new PageRequestFactory(Sort.Order.asc("name"),
			Sort.Order.asc("email"), Sort.Order.asc("role"));

	private final AppUserRepository users;

	UserService(AppUserRepository users) {
		this.users = users;
	}

	@PreAuthorize("hasRole('SUPERVISOR')")
	@Transactional(readOnly = true)
	Page<AppUser> list(SignedInUser user, PageQuery page) {
		return users.findByCompanyId(user.companyId(), PAGES.create(page));
	}

}
