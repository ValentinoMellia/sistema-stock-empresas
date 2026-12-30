package com.stockempresas.account;

import java.time.Clock;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.account.VerificationCodes.Purpose;
import com.stockempresas.mail.Mailer;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/** Another password for whoever forgot theirs. Neither the answers nor the delay tell who has an account. */
@Service
class PasswordResetService {

	private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

	private final AppUserRepository users;

	private final PasswordEncoder passwords;

	private final TransactionTemplate transaction;

	private final VerificationCodes codes;

	private final MailRequestLimit limit;

	private final CodeChannel channel;

	private final Mailer mailer;

	private final TaskExecutor background;

	private final Clock clock;

	PasswordResetService(AppUserRepository users, PasswordEncoder passwords, TransactionTemplate transaction,
			VerificationCodes codes, MailRequestLimit limit, CodeChannel channel, Mailer mailer,
			TaskExecutor background, Clock clock) {
		this.users = users;
		this.passwords = passwords;
		this.transaction = transaction;
		this.codes = codes;
		this.limit = limit;
		this.channel = channel;
		this.mailer = mailer;
		this.background = background;
		this.clock = clock;
	}

	/**
	 * Only the limit is checked before answering, the same for every email. The rest goes in another thread: waiting
	 * for the mail would tell that there is an account. If the application stops first, that mail is lost and the
	 * person asks again. The limit has its own key: using up the one of the registration does not use up this one.
	 */
	void request(String email) {
		limit.take("password-reset:" + email);
		inBackground("mail", () -> sendCode(email));
	}

	private void sendCode(String email) {
		Optional<AppUser> account = users.findWithCompanyByEmail(email).filter(AppUser::canResetPassword);
		if (account.isEmpty()) {
			log.info("Password reset: no mail, nobody can use it");
			return;
		}
		channel.send(email, Purpose.RESET_PASSWORD, codes.create(Purpose.RESET_PASSWORD, account.get().id()));
		log.info("Password reset: code sent. userId={}", account.get().id());
	}

	/** Fixed text, without the code or the password. */
	private void sendNotice(String email) {
		mailer.send(email, "Cambió la contraseña de tu cuenta", """
				La contraseña de tu cuenta cambió y se cerraron las sesiones que estaban abiertas.
				Si fuiste vos, no hace falta que hagas nada. Si no, elegí otra con «Olvidé mi contraseña», en la \
				pantalla para ingresar, y cambiá también la de tu mail.
				""");
	}

	/** Whatever happens to the mail, also with the queue full, the answer is the same and only the log tells. */
	private void inBackground(String what, Runnable sending) {
		try {
			background.execute(() -> {
				try {
					sending.run();
				}
				catch (RuntimeException ex) {
					logNotSent(what, ex);
				}
			});
		}
		catch (TaskRejectedException ex) {
			logNotSent(what, ex);
		}
	}

	/** Only the class: the message could carry the email. */
	private static void logNotSent(String what, RuntimeException ex) {
		log.warn("Password reset: the {} was not sent. failure={}", what, ex.getClass().getSimpleName());
	}

	/**
	 * The hash is slow on purpose, so it is made first and for everybody: without an account it takes the same, and no
	 * row is locked meanwhile. The code is used before the transaction, so of two requests at once only one gets there.
	 */
	void confirm(PasswordResetRequest request) {
		String newHash = passwords.encode(request.password());
		Optional<Long> userId = users.findWithCompanyByEmail(request.email())
			.filter(AppUser::canResetPassword)
			.map(AppUser::id);
		if (userId.isEmpty() || !codes.use(Purpose.RESET_PASSWORD, userId.get(), request.code())
				|| !changePassword(userId.get(), newHash)) {
			log.info("Password reset refused");
			throw new BusinessException(ErrorCode.INVALID_CODE);
		}
		// Whoever knew the old password may have used up the codes of the owner.
		limit.forget(MailRequestLimit.signInOf(userId.get()));
		log.info("Password changed. userId={}", userId.get());
		// After the commit, so it never tells about a change that did not happen.
		inBackground("notice", () -> sendNotice(request.email()));
	}

	/** False if the person was deactivated, or their company suspended, meanwhile. */
	private boolean changePassword(Long userId, String newHash) {
		return transaction.execute(status -> {
			AppUser user = users.findByIdForUpdate(userId);
			if (user == null || !user.canResetPassword()) {
				return false;
			}
			// The new date also stops the open sessions and the sign ins that wait for a code.
			user.changePassword(newHash, clock.instant());
			user.forgetFailures();
			return true;
		});
	}

}
