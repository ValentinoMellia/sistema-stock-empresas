package com.stockempresas.network;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/** The network is always the one of the company of the session: no operation takes its id. */
@Service
class NetworkService {

	private final NetworkRepository networks;

	NetworkService(NetworkRepository networks) {
		this.networks = networks;
	}

	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Network find(SignedInUser user) {
		return own(user);
	}

	/**
	 * It does not ask first whether there is one: two administrators creating it at once would both
	 * be told that there is none. The database decides.
	 */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional
	Network create(SignedInUser user, CreateNetworkRequest request) {
		user.requireSelling();
		Network network = networks.save(new Network(user.companyId(), request.name()));
		try {
			networks.flush();
		}
		catch (DataIntegrityViolationException ex) {
			throw translated(ex, "network_company_id_key", ErrorCode.NETWORK_EXISTS);
		}
		return network;
	}

	private Network own(SignedInUser user) {
		return networks.findByCompanyId(user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
	}

	/** Only that constraint has an answer of its own: any other failure goes on as it came. */
	private RuntimeException translated(DataIntegrityViolationException failure, String constraint, ErrorCode code) {
		boolean broke = failure.getCause() instanceof ConstraintViolationException broken
				&& constraint.equals(broken.getConstraintName());
		return broke ? new BusinessException(code) : failure;
	}

}
