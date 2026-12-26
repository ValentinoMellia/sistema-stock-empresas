package com.stockempresas.account;

import java.util.Optional;

import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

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

	private final Mailer mailer;

	RegistrationService(CompanyRepository companies, AppUserRepository users, PasswordEncoder passwords,
			TransactionTemplate transaction, Mailer mailer) {
		this.companies = companies;
		this.users = users;
		this.passwords = passwords;
		this.transaction = transaction;
		this.mailer = mailer;
	}

	/** The mail goes after the commit: if it fails, the account stays and registering again works. */
	void register(RegistrationRequest request) {
		String passwordHash = passwords.encode(request.person().password());
		Optional<Long> registered = store(request, passwordHash);
		if (registered.isEmpty()) {
			// Fixed text: with a name in it, anyone could use it to write to other people.
			mailer.send(request.person().email(), "Ya tenés una cuenta", """
					Alguien quiso registrar una empresa con este mail, que ya tiene una cuenta.
					Si fuiste vos, ingresá con tu contraseña de siempre. Si no, no hace falta que hagas nada.
					""");
		}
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

	/** The new person, or empty if the email belongs to a confirmed account. */
	private Optional<Long> replaceOrCreate(RegistrationRequest request, String passwordHash) {
		var company = request.company();
		var person = request.person();
		users.waitForOtherRegistrationsOf(person.email());
		Optional<AppUser> sameEmail = users.findByEmailForUpdate(person.email());
		Optional<AppUser> unconfirmed = sameEmail.filter(user -> !user.emailConfirmed());

		// Decided before looking at the email: a used CUIT answers the same for every email.
		Optional<Long> cuitOwner = companies.findByCuit(company.cuit()).map(Company::id);
		if (cuitOwner.isPresent() && !cuitOwner.equals(unconfirmed.map(user -> user.company().id()))) {
			throw new BusinessException(ErrorCode.CUIT_TAKEN);
		}
		if (sameEmail.isPresent() && unconfirmed.isEmpty()) {
			log.info("Registration with the email of a confirmed account. userId={}", sameEmail.get().id());
			return Optional.empty();
		}
		unconfirmed.ifPresent(this::delete);

		AppUser admin = users.save(new AppUser(companies.save(new Company(company.name(), company.cuit(), company.type())),
				person.name(), person.email(), person.phone(), passwordHash, Role.ADMIN));
		log.info("Company registered. userId={}", admin.id());
		return Optional.of(admin.id());
	}

	private void delete(AppUser unconfirmed) {
		users.delete(unconfirmed);
		companies.delete(unconfirmed.company());
		// By itself Hibernate inserts before deleting, and the CUIT or the email would be repeated.
		users.flush();
	}

}
