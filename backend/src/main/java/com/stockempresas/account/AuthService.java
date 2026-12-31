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

import com.stockempresas.account.VerificationCodes.Purpose;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.TooManyRequestsException;

/**
 * Sign in and two factor. A wrong password, an unknown email and a deactivated person answer the same, also
 * the wait after too many failures, so the answer does not tell who has an account. UnknownEmailLockout says
 * what is left to tell them apart.
 */
@Service
class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	private final AppUserRepository users;

	private final PasswordEncoder passwords;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final LockoutProperties lockout;

	private final UnknownEmailLockout unknownEmails;

	private final VerificationCodes codes;

	private final MailRequestLimit limit;

	private final CodeChannel channel;

	/** Compared when the email has no account, so that both cases take a similar time. */
	private final String hashForUnknownEmails;

	AuthService(AppUserRepository users, PasswordEncoder passwords, TransactionTemplate transaction, Clock clock,
			LockoutProperties lockout, UnknownEmailLockout unknownEmails, VerificationCodes codes,
			MailRequestLimit limit, CodeChannel channel) {
		this.users = users;
		this.passwords = passwords;
		this.transaction = transaction;
		this.clock = clock;
		this.lockout = lockout;
		this.unknownEmails = unknownEmails;
		this.codes = codes;
		this.limit = limit;
		this.channel = channel;
		this.hashForUnknownEmails = passwords.encode("no account has this password");
	}

	/**
	 * Comparing a hash is slow on purpose, so it is done without a transaction: no connection
	 * is taken and no row is locked meanwhile. The decision is made afterwards, in a short one.
	 *
	 * <p>With two factor on, the right password only sends a code, and finishSignIn does the rest.
	 */
	SignInResult signIn(String email, String password) {
		Optional<AppUser> found = users.findByEmail(email);
		if (found.isEmpty()) {
			throw refusedAsUnknown(email, password);
		}
		SignedInUser user = checkPassword(found.get(), password, this::startSignIn);
		if (user.twoFactor()) {
			PendingSignIn pending = sendCode(user.id(), found.get().email(), user.passwordChangedAt());
			log.info("Sign in waits for the code. userId={}", user.id());
			return new SignInResult(null, pending);
		}
		log.info("Sign in. userId={}", user.id());
		return new SignInResult(user, null);
	}

	/** In the same order as checkPassword: the wait, the slow comparison, and the wait again before counting. */
	private BusinessException refusedAsUnknown(String email, String password) {
		Duration wait = unknownEmails.waitOf(email);
		if (wait.isZero()) {
			passwords.matches(password, hashForUnknownEmails);
			wait = unknownEmails.recordFailure(email);
		}
		if (wait.isPositive()) {
			log.info("Sign in refused while waiting. Unknown email");
			return new TooManyRequestsException(wait);
		}
		log.info("Sign in failed. Unknown email");
		return new BusinessException(ErrorCode.BAD_CREDENTIALS);
	}

	/** The second step. The person is read again: they may have been deactivated, or their company suspended. */
	SignedInUser finishSignIn(PendingSignIn pending, String code) {
		if (!stillWaits(pending)) {
			log.info("Sign in failed: nobody waits for a code");
			throw new BusinessException(ErrorCode.INVALID_CODE);
		}
		if (!codes.use(Purpose.SIGN_IN, pending.userId(), code)) {
			log.info("Sign in failed: wrong code. userId={}", pending.userId());
			throw new BusinessException(ErrorCode.INVALID_CODE);
		}
		SignedInUser signedIn = transaction.execute(status -> {
			AppUser user = users.findByIdForUpdate(pending.userId());
			// Checked again: the password may have changed since the code was used.
			if (user == null || !user.active() || !user.samePasswordSince(pending.passwordChangedAt())) {
				log.info("Sign in failed: user deactivated or password changed. userId={}", pending.userId());
				throw new BusinessException(ErrorCode.INVALID_CODE);
			}
			if (user.companySuspended()) {
				throw refusedBySuspension(user);
			}
			user.forgetFailures();
			return user.toSignedInUser();
		});
		log.info("Sign in. userId={}", signedIn.id());
		return signedIn;
	}

	/** Another code, and five more minutes to write it. If the mail fails, the wait stays as it was. */
	PendingSignIn resendCode(PendingSignIn pending) {
		if (!stillWaits(pending)) {
			throw new BusinessException(ErrorCode.SESSION_REQUIRED);
		}
		AppUser user = users.findWithCompany(pending.userId()).filter(AppUser::canKeepWorking)
			.orElseThrow(() -> new BusinessException(ErrorCode.SESSION_REQUIRED));
		PendingSignIn renewed = sendCode(user.id(), user.email(), pending.passwordChangedAt());
		log.info("Code sent again. userId={}", user.id());
		return renewed;
	}

	/** With another password it waits no more: whoever knew the old one must not spend the attempts of the new code. */
	private boolean stillWaits(PendingSignIn pending) {
		return pending != null && pending.waitsAt(clock.instant()) && users.findWithCompany(pending.userId())
			.filter(user -> user.samePasswordSince(pending.passwordChangedAt()))
			.isPresent();
	}

	/**
	 * The limit has its own key: anyone can use up the one of the registration, which goes by email. This one is
	 * reached only with the right password. The mail goes outside of a transaction.
	 */
	private PendingSignIn sendCode(Long userId, String email, Instant passwordChangedAt) {
		limit.take(MailRequestLimit.signInOf(userId));
		channel.send(email, Purpose.SIGN_IN, codes.create(Purpose.SIGN_IN, userId));
		return new PendingSignIn(userId, clock.instant().plus(VerificationCodes.LIFETIME), passwordChangedAt);
	}

	/** Whoever finds a session open must not leave the account without the code. Turning it on takes nothing away. */
	@PreAuthorize("isAuthenticated()")
	void turnOffTwoFactor(SignedInUser user, String password) {
		AppUser found = users.findWithCompany(user.id())
			.orElseThrow(() -> new BusinessException(ErrorCode.BAD_CREDENTIALS));
		checkPassword(found, password, person -> {
			person.turnTwoFactor(false);
			return new Attempt(person.toSignedInUser(), null);
		});
		log.info("Two factor turned off. userId={}", user.id());
	}

	/** From the next sign in, the password alone is not enough. */
	@PreAuthorize("isAuthenticated()")
	void turnOnTwoFactor(SignedInUser user) {
		transaction.executeWithoutResult(status -> users.findByIdForUpdate(user.id()).turnTwoFactor(true));
		log.info("Two factor turned on. userId={}", user.id());
	}

	/** Both uses count the failures together: an open session must not serve to try passwords without a limit. */
	private SignedInUser checkPassword(AppUser user, String password, Function<AppUser, Attempt> whenRight) {
		Duration wait = user.waitAt(clock.instant());
		if (wait.isPositive()) {
			throw refusedWhileWaiting(user, wait);
		}
		boolean rightPassword = passwords.matches(password, user.passwordHash());

		Attempt attempt = transaction
			.execute(status -> decide(user.id(), user.passwordHash(), rightPassword, whenRight));
		// Throwing inside the transaction would undo the failed attempt that was just counted.
		if (attempt.rejection() != null) {
			throw attempt.rejection();
		}
		return attempt.user();
	}

	/** The person as the database has them now, or empty if they can no longer use the system or changed the password. */
	Optional<SignedInUser> reread(SignedInUser user) {
		return users.findWithCompany(user.id())
			.filter(AppUser::canKeepWorking)
			.filter(current -> current.samePasswordSince(user.passwordChangedAt()))
			.map(AppUser::toSignedInUser);
	}

	/** Everything is checked again: other attempts may have finished while this one compared the password. */
	private Attempt decide(Long userId, String comparedHash, boolean rightPassword,
			Function<AppUser, Attempt> whenRight) {
		AppUser user = users.findByIdForUpdate(userId);
		if (user == null) {
			// A new registration replaced this account, which had not confirmed its email.
			log.info("Password refused. The account is gone. userId={}", userId);
			return Attempt.rejected(new BusinessException(ErrorCode.BAD_CREDENTIALS));
		}
		Instant now = clock.instant();
		Duration wait = user.waitAt(now);
		if (wait.isPositive()) {
			return Attempt.rejected(refusedWhileWaiting(user, wait));
		}
		boolean samePassword = comparedHash.equals(user.passwordHash());
		if (!rightPassword || !samePassword || !user.active()) {
			user.recordFailure(now, lockout);
			log.info("Password refused. userId={}", userId);
			return Attempt.rejected(new BusinessException(ErrorCode.BAD_CREDENTIALS));
		}
		return whenRight.apply(user);
	}

	private Attempt startSignIn(AppUser user) {
		if (!user.emailConfirmed()) {
			log.info("Sign in refused: email not confirmed. userId={}", user.id());
			return Attempt.rejected(new BusinessException(ErrorCode.EMAIL_NOT_CONFIRMED));
		}
		if (user.companySuspended()) {
			return Attempt.rejected(refusedBySuspension(user));
		}
		// With two factor on, whoever has only the password must not start the count again.
		if (!user.twoFactor()) {
			user.forgetFailures();
		}
		return new Attempt(user.toSignedInUser(), null);
	}

	private BusinessException refusedBySuspension(AppUser user) {
		log.info("Sign in refused: company suspended. userId={}", user.id());
		return new BusinessException(ErrorCode.COMPANY_SUSPENDED, ErrorCode.COMPANY_SUSPENDED.detail(),
				Map.of("reason", user.company().suspensionReason()));
	}

	private BusinessException refusedWhileWaiting(AppUser user, Duration wait) {
		log.info("Password refused while waiting. userId={}", user.id());
		return new TooManyRequestsException(wait);
	}

	/** Either who signed in or, when a code is still missing, who has to write it. */
	record SignInResult(SignedInUser user, PendingSignIn pending) {
	}

	/** Either who the person is or why not. */
	private record Attempt(SignedInUser user, BusinessException rejection) {

		static Attempt rejected(BusinessException rejection) {
			return new Attempt(null, rejection);
		}

	}

}
