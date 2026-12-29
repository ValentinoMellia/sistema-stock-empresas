package com.stockempresas.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PageRequestFactory;

/** The company and the person who asks always come from the session, never from the screen. */
@Service
class UserService {

	private static final Logger log = LoggerFactory.getLogger(UserService.class);

	private static final PageRequestFactory PAGES = new PageRequestFactory(Sort.Order.asc("name"),
			Sort.Order.asc("email"), Sort.Order.asc("role"));

	private final AppUserRepository users;

	private final CompanyRepository companies;

	UserService(AppUserRepository users, CompanyRepository companies) {
		this.users = users;
		this.companies = companies;
	}

	/** Also the inactive ones. Only for a supervisor or an administrator. */
	@PreAuthorize("hasRole('SUPERVISOR')")
	@Transactional(readOnly = true)
	Page<AppUser> list(SignedInUser user, PageQuery page) {
		return users.findByCompanyId(user.companyId(), PAGES.create(page));
	}

	/**
	 * Does not bring back someone who is inactive. 404 for a person of another company, and 409 LAST_ADMIN
	 * if no active administrator would be left.
	 */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional
	AppUser changeRole(SignedInUser user, Long id, Role newRole) {
		AppUser person = findToChange(user, id);
		Role oldRole = person.role();
		if (oldRole == newRole) {
			return person;
		}
		keepAnAdministrator(user, person);
		person.changeRole(newRole);
		log.info("Role changed from {} to {}. userId={} by={}", oldRole, newRole, id, user.id());
		return person;
	}

	/** LiveUserFilter closes the open session on the next request. */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional
	void deactivate(SignedInUser user, Long id) {
		AppUser person = findToChange(user, id);
		if (!person.active()) {
			return;
		}
		keepAnAdministrator(user, person);
		person.deactivate();
		log.info("User deactivated. userId={} by={}", id, user.id());
	}

	/**
	 * Locks the company first. Two administrators who deactivate each other change two different rows, and
	 * each one would still see the other active. While waiting, whoever asks may have lost the role,
	 * or the company may have been suspended.
	 */
	private AppUser findToChange(SignedInUser user, Long id) {
		companies.findByIdForUpdate(user.companyId());
		if (!users.isActiveAdministrator(user.id(), user.companyId())) {
			throw new BusinessException(ErrorCode.NOT_ALLOWED);
		}
		return users.findByIdAndCompanyIdForUpdate(id, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
	}

	/**
	 * Asking for another one is enough: whoever asks is an active administrator, so the answer is no only
	 * when they are the last one and act on themselves.
	 */
	private void keepAnAdministrator(SignedInUser user, AppUser person) {
		if (!users.hasAnotherActiveAdministrator(user.companyId(), person.id())) {
			throw new BusinessException(ErrorCode.LAST_ADMIN);
		}
	}

}
