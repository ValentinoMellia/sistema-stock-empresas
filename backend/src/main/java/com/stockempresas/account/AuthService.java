package com.stockempresas.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.TooManyRequestsException;

@Service
class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	private final AppUserRepository users;

	private final PasswordEncoder passwords;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final LockoutProperties lockout;

	/** Compared when the email has no account, so that both cases take a similar time. */
	private final String hashForUnknownEmails;

	AuthService(AppUserRepository users, PasswordEncoder passwords, TransactionTemplate transaction, Clock clock,
			LockoutProperties lockout) {
		this.users = users;
		this.passwords = passwords;
		this.transaction = transaction;
		this.clock = clock;
		this.lockout = lockout;
		this.hashForUnknownEmails = passwords.encode("no account has this password");
	}

	/**
	 * The rejection is thrown when the transaction has already ended: throwing it inside
	 * would undo the failed attempt that was just counted.
	 */
	SignedInUser signIn(String email, String password) {
		Attempt attempt = transaction.execute(status -> check(email, password));
		if (attempt.rejection() != null) {
			throw attempt.rejection();
		}
		log.info("Sign in. userId={}", attempt.user().id());
		return attempt.user();
	}

	/** The person as the database has them now, or empty if they can no longer use the system. */
	Optional<SignedInUser> reread(Long userId) {
		return users.findWithCompany(userId).filter(AppUser::canKeepWorking).map(AppUser::toSignedInUser);
	}

	private Attempt check(String email, String password) {
		Optional<AppUser> found = users.findByEmailForUpdate(email);
		if (found.isEmpty()) {
			passwords.matches(password, hashForUnknownEmails);
			log.info("Sign in failed. Unknown email");
			return Attempt.rejected(new BusinessException(ErrorCode.BAD_CREDENTIALS));
		}
		AppUser user = found.get();
		Instant now = clock.instant();
		Duration wait = user.waitAt(now);
		if (wait.isPositive()) {
			log.info("Sign in refused while waiting. userId={}", user.id());
			return Attempt.rejected(new TooManyRequestsException(wait));
		}
		boolean rightPassword = passwords.matches(password, user.passwordHash());
		if (!rightPassword || !user.active()) {
			user.recordFailure(now, lockout);
			log.info("Sign in failed. userId={}", user.id());
			return Attempt.rejected(new BusinessException(ErrorCode.BAD_CREDENTIALS));
		}
		if (!user.emailConfirmed()) {
			return Attempt.rejected(new BusinessException(ErrorCode.EMAIL_NOT_CONFIRMED));
		}
		if (user.companySuspended()) {
			return Attempt.rejected(new BusinessException(ErrorCode.COMPANY_SUSPENDED,
					ErrorCode.COMPANY_SUSPENDED.detail(), Map.of("reason", user.company().suspensionReason())));
		}
		user.forgetFailures();
		return new Attempt(user.toSignedInUser(), null);
	}

	/** Either who signed in or why not. */
	private record Attempt(SignedInUser user, BusinessException rejection) {

		static Attempt rejected(BusinessException rejection) {
			return new Attempt(null, rejection);
		}

	}

}
