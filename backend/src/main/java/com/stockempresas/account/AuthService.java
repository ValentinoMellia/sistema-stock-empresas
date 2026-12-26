package com.stockempresas.account;

import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

@Service
class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	private final AppUserRepository users;

	private final PasswordEncoder passwords;

	/** Compared when the email has no account, so that both cases take a similar time. */
	private final String hashForUnknownEmails;

	AuthService(AppUserRepository users, PasswordEncoder passwords) {
		this.users = users;
		this.passwords = passwords;
		this.hashForUnknownEmails = passwords.encode("no account has this password");
	}

	SignedInUser signIn(String email, String password) {
		Optional<AppUser> found = users.findByEmail(email);
		if (found.isEmpty()) {
			passwords.matches(password, hashForUnknownEmails);
			log.info("Sign in failed. Unknown email");
			throw new BusinessException(ErrorCode.BAD_CREDENTIALS);
		}
		AppUser user = found.get();
		boolean rightPassword = passwords.matches(password, user.passwordHash());
		if (!rightPassword || !user.active()) {
			log.info("Sign in failed. userId={}", user.id());
			throw new BusinessException(ErrorCode.BAD_CREDENTIALS);
		}
		if (!user.emailConfirmed()) {
			throw new BusinessException(ErrorCode.EMAIL_NOT_CONFIRMED);
		}
		if (user.companySuspended()) {
			throw new BusinessException(ErrorCode.COMPANY_SUSPENDED, ErrorCode.COMPANY_SUSPENDED.detail(),
					Map.of("reason", user.company().suspensionReason()));
		}
		log.info("Sign in. userId={}", user.id());
		return user.toSignedInUser();
	}

}
