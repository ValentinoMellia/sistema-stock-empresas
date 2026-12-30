package com.stockempresas.account;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import jakarta.validation.Validator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import com.stockempresas.account.RegistrationRequest.NewPerson;

/**
 * Creates the account that administers the platform when the application starts: nobody can register as one. It never
 * changes an account that exists, and never stops the start: whatever is wrong is only a warning, without the values.
 */
@Component
class PlatformAdminSetup implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(PlatformAdminSetup.class);

	private static final String NAME = "Administración de la plataforma";

	/** The table asks for one. Nobody sees it. */
	private static final String NO_PHONE = "0000000000";

	/** The public account of compose.yaml. Its password, which anyone can read, only works with its email. */
	private static final String DEMO_EMAIL = "admin@plataforma.example";

	private static final String DEMO_PASSWORD = "demo-password-2026";

	private final PlatformAdminProperties account;

	private final AppUserRepository users;

	private final PasswordEncoder passwords;

	private final TransactionTemplate transaction;

	private final Validator validator;

	private final Clock clock;

	PlatformAdminSetup(PlatformAdminProperties account, AppUserRepository users, PasswordEncoder passwords,
			TransactionTemplate transaction, Validator validator, Clock clock) {
		this.account = account;
		this.users = users;
		this.passwords = passwords;
		this.transaction = transaction;
		this.validator = validator;
		this.clock = clock;
	}

	@Override
	public void run(ApplicationArguments args) {
		// The same rules as whoever registers.
		var person = new NewPerson(NAME, account.email(), NO_PHONE, account.password());
		// Changing the email, or removing it, leaves the previous account working.
		users.findOtherActivePlatformAdministrators(Objects.requireNonNullElse(person.email(), ""))
			.forEach(id -> log.warn("Another platform administrator is still active. userId={}", id));
		if (!StringUtils.hasText(person.email())) {
			log.warn("Platform administrator not created: PLATFORM_ADMIN_EMAIL is missing");
			return;
		}
		if (!StringUtils.hasText(person.password())
				|| DEMO_PASSWORD.equals(person.password()) && !DEMO_EMAIL.equals(person.email())) {
			log.warn("Platform administrator not created: PLATFORM_ADMIN_PASSWORD is missing");
			return;
		}
		List<String> wrong = validator.validate(person)
			.stream()
			.map(violation -> violation.getPropertyPath().toString())
			.distinct()
			.sorted()
			.toList();
		if (!wrong.isEmpty()) {
			log.warn("Platform administrator not created: the account is not valid: {}", wrong);
			return;
		}
		transaction.executeWithoutResult(status -> createOnce(person));
	}

	/** Two starts at once go one by one, also with a registration of that email: the second one finds the account. */
	private void createOnce(NewPerson person) {
		users.waitForOtherRegistrationsOf(person.email());
		Optional<AppUser> known = users.findByEmail(person.email());
		if (known.isPresent()) {
			if (known.get().role() == Role.PLATFORM_ADMIN) {
				log.info("Platform administrator already created: its password did not change. userId={}",
						known.get().id());
			}
			else {
				log.warn("Platform administrator not created: the email belongs to someone of a company. userId={}",
						known.get().id());
			}
			return;
		}
		Instant now = clock.instant();
		var admin = new AppUser(null, person.name(), person.email(), person.phone(), passwords.encode(person.password()),
				Role.PLATFORM_ADMIN, now);
		admin.confirmEmail(now);
		log.info("Platform administrator created. userId={}", users.save(admin).id());
	}

}
