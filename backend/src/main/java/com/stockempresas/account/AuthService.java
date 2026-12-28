package com.stockempresas.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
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
	 * Comparing a hash is slow on purpose, so it is done without a transaction: no connection
	 * is taken and no row is locked meanwhile. The decision is made afterwards, in a short one.
	 */
	SignedInUser signIn(String email, String password) {
		Optional<AppUser> found = users.findByEmail(email);
		if (found.isEmpty()) {
			passwords.matches(password, hashForUnknownEmails);
			log.info("Sign in failed. Unknown email");
			throw new BusinessException(ErrorCode.BAD_CREDENTIALS);
		}
		SignedInUser user = checkPassword(found.get(), password, PasswordUse.SIGN_IN, this::startSession);
		log.info("Sign in. userId={}", user.id());
		return user;
	}

	/** Whoever finds a session open must not leave the account without the code. Turning it on takes nothing away. */
	@PreAuthorize("isAuthenticated()")
	void turnOffTwoFactor(SignedInUser user, String password) {
		AppUser found = users.findWithCompany(user.id()).orElseThrow(PasswordUse.TURN_OFF::wrongPassword);
		checkPassword(found, password, PasswordUse.TURN_OFF, person -> {
			person.turnTwoFactor(false);
			return new Attempt(person.toSignedInUser(), null);
		});
		log.info("Two factor turned off. userId={}", user.id());
	}

	@PreAuthorize("isAuthenticated()")
	void turnOnTwoFactor(SignedInUser user) {
		transaction.executeWithoutResult(status -> users.findByIdForUpdate(user.id()).turnTwoFactor(true));
		log.info("Two factor turned on. userId={}", user.id());
	}

	/** Both uses count the failures together: an open session must not serve to try passwords without a limit. */
	private SignedInUser checkPassword(AppUser user, String password, PasswordUse use,
			Function<AppUser, Attempt> whenRight) {
		Duration wait = user.waitAt(clock.instant());
		if (wait.isPositive()) {
			throw refusedWhileWaiting(user, wait, use);
		}
		boolean rightPassword = passwords.matches(password, user.passwordHash());

		Attempt attempt = transaction
			.execute(status -> decide(user.id(), user.passwordHash(), rightPassword, use, whenRight));
		// Throwing inside the transaction would undo the failed attempt that was just counted.
		if (attempt.rejection() != null) {
			throw attempt.rejection();
		}
		return attempt.user();
	}

	/** The person as the database has them now, or empty if they can no longer use the system. */
	Optional<SignedInUser> reread(Long userId) {
		return users.findWithCompany(userId).filter(AppUser::canKeepWorking).map(AppUser::toSignedInUser);
	}

	/** Everything is checked again: other attempts may have finished while this one compared the password. */
	private Attempt decide(Long userId, String comparedHash, boolean rightPassword, PasswordUse use,
			Function<AppUser, Attempt> whenRight) {
		AppUser user = users.findByIdForUpdate(userId);
		if (user == null) {
			// A new registration replaced this account, which had not confirmed its email.
			log.info("{} failed. The account is gone. userId={}", use.text, userId);
			return Attempt.rejected(use.wrongPassword());
		}
		Instant now = clock.instant();
		Duration wait = user.waitAt(now);
		if (wait.isPositive()) {
			return Attempt.rejected(refusedWhileWaiting(user, wait, use));
		}
		boolean samePassword = comparedHash.equals(user.passwordHash());
		if (!rightPassword || !samePassword || !user.active()) {
			user.recordFailure(now, lockout);
			log.info("{} failed. userId={}", use.text, userId);
			return Attempt.rejected(use.wrongPassword());
		}
		return whenRight.apply(user);
	}

	private Attempt startSession(AppUser user) {
		if (!user.emailConfirmed()) {
			log.info("Sign in refused: email not confirmed. userId={}", user.id());
			return Attempt.rejected(new BusinessException(ErrorCode.EMAIL_NOT_CONFIRMED));
		}
		if (user.companySuspended()) {
			log.info("Sign in refused: company suspended. userId={}", user.id());
			return Attempt.rejected(new BusinessException(ErrorCode.COMPANY_SUSPENDED,
					ErrorCode.COMPANY_SUSPENDED.detail(), Map.of("reason", user.company().suspensionReason())));
		}
		user.forgetFailures();
		return new Attempt(user.toSignedInUser(), null);
	}

	private BusinessException refusedWhileWaiting(AppUser user, Duration wait, PasswordUse use) {
		log.info("{} refused while waiting. userId={}", use.text, user.id());
		return new TooManyRequestsException(wait);
	}

	/** What the password was asked for: how the log names it, and what the person reads when it is wrong. */
	private enum PasswordUse {

		SIGN_IN("Sign in", ErrorCode.BAD_CREDENTIALS.detail()),
		TURN_OFF("Turning two factor off", "La contraseña no es correcta.");

		private final String text;

		private final String wrongDetail;

		PasswordUse(String text, String wrongDetail) {
			this.text = text;
			this.wrongDetail = wrongDetail;
		}

		private BusinessException wrongPassword() {
			return new BusinessException(ErrorCode.BAD_CREDENTIALS, wrongDetail);
		}

	}

	/** Either who the person is or why not. */
	private record Attempt(SignedInUser user, BusinessException rejection) {

		static Attempt rejected(BusinessException rejection) {
			return new Attempt(null, rejection);
		}

	}

}
