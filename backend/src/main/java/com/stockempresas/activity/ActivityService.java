package com.stockempresas.activity;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.PageQuery;

/** The activity of the company of who asks. */
@Service
class ActivityService {

	private final ActivityHistory history;

	ActivityService(ActivityHistory history) {
		this.history = history;
	}

	@PreAuthorize("hasRole('SUPERVISOR')")
	@Transactional(readOnly = true)
	Page<ActivityResponse> list(SignedInUser user, PageQuery page) {
		page.refuseSort();
		return history.find(user.companyId(), PageRequest.of(page.page(), page.size()));
	}

}
