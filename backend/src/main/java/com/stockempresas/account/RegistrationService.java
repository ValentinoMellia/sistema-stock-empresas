package com.stockempresas.account;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.account.VerificationCodes.Purpose;
import com.stockempresas.mail.Mailer;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/** Hashing a password and sending a mail are slow, so both are done without a transaction. */
@Service
class RegistrationService {

	private static final Logger log = LoggerFactory.getLogger(RegistrationService.class);

	private final CompanyRepository companies;

	private final AppUserRepository users;

	private final PasswordEncoder passwords;

	private final TransactionTemplate transaction;

	private final VerificationCodes codes;

	private final MailRequestLimit limit;

	private final CodeChannel channel;

	private final Mailer mailer;

	private final Clock clock;

	/** Compared when there is nothing to confirm, so that every case takes a similar time. */
	private final String hashForUnknownEmails;

	RegistrationService(CompanyRepository companies, AppUserRepository users, PasswordEncoder passwords,
			TransactionTemplate transaction, VerificationCodes codes, MailRequestLimit limit, CodeChannel channel,
			Mailer mailer, Clock clock) {
		this.companies = companies;
		this.users = users;
		this.passwords = passwords;
		this.transaction = transaction;
		this.codes = codes;
		this.limit = limit;
		this.channel = channel;
		this.mailer = mailer;
		this.clock = clock;
		this.hashForUnknownEmails = passwords.encode("no account has this password");
	}

	/**
	 * The mail goes after the commit: if it fails (503), the account stays and registering again works.
	 * The other refusals are a 409 CUIT_TAKEN and, with too many mails to one address, a 429.
	 */
	void register(RegistrationRequest request) {
		String email = request.person().email();
		Instant counted = limit.take(email);
		String passwordHash = passwords.encode(request.person().password());
		Optional<Long> registered;
		try {
			registered = store(request, passwordHash);
		}
		catch (BusinessException cuitTaken) {
			// It sent no mail, so whoever corrects the CUIT does not have to wait.
			limit.giveBack(email, counted);
			throw cuitTaken;
		}
		if (registered.isPresent()) {
			// Not inside the transaction: the database can still refuse it when it ends.
			log.info("Company registered. userId={}", registered.get());
			channel.send(email, Purpose.CONFIRM_EMAIL, codes.create(Purpose.CONFIRM_EMAIL, registered.get()));
		}
		else {
			// Fixed text: with a name in it, anyone could use it to write to other people.
			mailer.send(email, "Ya tenés una cuenta", """
					Alguien quiso registrar una empresa con este mail, que ya tiene una cuenta.
					Si fuiste vos, ingresá con tu contraseña de siempre. Si no, no hace falta que hagas nada.
					""");
		}
	}

	/** Answers the same when there is nothing to confirm: no account, already confirmed, or a suspended company. */
	void resend(ResendCodeRequest request) {
		limit.take(request.email());
		Optional<AppUser> waiting = users.findWithCompanyByEmail(request.email()).filter(AppUser::waitsForConfirmation);
		if (waiting.isEmpty()) {
			log.info("Code not sent again: nothing to confirm");
			return;
		}
		channel.send(request.email(), Purpose.CONFIRM_EMAIL, codes.create(Purpose.CONFIRM_EMAIL, waiting.get().id()));
		log.info("Code sent again. userId={}", waiting.get().id());
	}

	/**
	 * Asks for the password too. Without it, someone could register with the email of another person,
	 * who would activate the account for them by writing the code that arrived.
	 */
	void confirm(EmailConfirmationRequest request) {
		Optional<AppUser> unconfirmed = users.findByEmail(request.email()).filter(user -> !user.emailConfirmed());
		boolean rightPassword = passwords.matches(request.password(),
				unconfirmed.map(AppUser::passwordHash).orElse(hashForUnknownEmails));
		if (unconfirmed.isEmpty() || !useCode(unconfirmed.get().id(), request.code(), rightPassword)
				|| !confirmEmail(unconfirmed.get().id())) {
			log.info("Email confirmation failed");
			throw new BusinessException(ErrorCode.INVALID_CODE);
		}
		log.info("Email confirmed. userId={}", unconfirmed.get().id());
	}

	/** A wrong password spends an attempt: whoever has the code must not try many of them. */
	private boolean useCode(Long userId, String code, boolean rightPassword) {
		if (!rightPassword) {
			codes.spendAttempt(Purpose.CONFIRM_EMAIL, userId);
			return false;
		}
		return codes.use(Purpose.CONFIRM_EMAIL, userId, code);
	}

	/** False if another registration replaced this one meanwhile: the new one has another id. */
	private boolean confirmEmail(Long userId) {
		return transaction.execute(status -> {
			AppUser user = users.findByIdForUpdate(userId);
			if (user == null) {
				return false;
			}
			user.confirmEmail(clock.instant());
			return true;
		});
	}

	/** Asking first is not enough: when two companies use a CUIT at once, both see it free and the database decides. */
	private Optional<Long> store(RegistrationRequest request, String passwordHash) {
		try {
			return transaction.execute(status -> replaceOrCreate(request, passwordHash));
		}
		catch (DataIntegrityViolationException ex) {
			if (ex.getCause() instanceof ConstraintViolationException broken
					&& "company_cuit_key".equals(broken.getConstraintName())) {
				throw new BusinessException(ErrorCode.CUIT_TAKEN);
			}
			throw ex;
		}
	}

	/** The new person, or empty if the email belongs to an account that must stay: confirmed, or of a suspended company. */
	private Optional<Long> replaceOrCreate(RegistrationRequest request, String passwordHash) {
		var company = request.company();
		var person = request.person();
		users.waitForOtherRegistrationsOf(person.email());
		Instant now = clock.instant();
		List<AppUser> found = users.findByEmailOrCuitForUpdate(person.email(), company.cuit());
		companies.findUnconfirmedForUpdate(found);
		Optional<AppUser> sameEmail = found.stream().filter(user -> user.email().equals(person.email())).findFirst();
		Optional<AppUser> replaceable = sameEmail.filter(AppUser::waitsForConfirmation);

		// Decided before looking at the email: a used CUIT answers the same for every email.
		// Read after waiting for the locks: if someone else took the CUIT meanwhile, its people were not found above.
		Optional<Company> cuitOwner = companies.findByCuit(company.cuit());
		List<AppUser> ownerPeople = cuitOwner.map(owner -> found.stream().filter(user -> user.worksAt(owner.id())).toList())
			.orElse(List.of());
		boolean ownerCanBeReplaced = !ownerPeople.isEmpty()
				&& ownerPeople.stream().allMatch(user -> user.expiredAt(now) || replaceable.filter(user::equals).isPresent());
		if (cuitOwner.isPresent() && !ownerCanBeReplaced) {
			throw new BusinessException(ErrorCode.CUIT_TAKEN);
		}
		if (sameEmail.isPresent() && replaceable.isEmpty()) {
			log.info("Registration with the email of an account that stays. userId={}", sameEmail.get().id());
			return Optional.empty();
		}
		// Often the same account, when someone registers again with the same data.
		delete(Stream.concat(replaceable.stream(), ownerPeople.stream()).distinct().toList());

		AppUser admin = users.save(new AppUser(companies.save(new Company(company.name(), company.cuit(), company.type())),
				person.name(), person.email(), person.phone(), passwordHash, Role.ADMIN, now));
		return Optional.of(admin.id());
	}

	/**
	 * With their companies: whoever has not confirmed is always alone there, because inviting others asks for
	 * signing in. Needs the transaction of whoever calls, with the people and their companies already locked.
	 */
	void delete(List<AppUser> unconfirmed) {
		unconfirmed.forEach(users::delete);
		unconfirmed.forEach(user -> companies.delete(user.company()));
		// By itself Hibernate inserts before deleting, and the CUIT or the email would be repeated.
		users.flush();
	}

}
