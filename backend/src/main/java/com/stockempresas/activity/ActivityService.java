package com.stockempresas.activity;

import java.time.Clock;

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

	/** A list over a long history must not hold a connection for as long as it takes. */
	private static final int MAX_SECONDS = 5;

	private final ActivityHistory history;

	private final Clock clock;

	ActivityService(ActivityHistory history, Clock clock) {
		this.history = history;
		this.clock = clock;
	}

	@PreAuthorize("hasRole('SUPERVISOR')")
	@Transactional(readOnly = true, timeout = MAX_SECONDS)
	Page<ActivityResponse> list(SignedInUser user, ActivityFilter filter, PageQuery page) {
		page.refuseSort();
		return history.find(user.companyId(), filter.at(clock.instant()), PageRequest.of(page.page(), page.size()));
	}

}
