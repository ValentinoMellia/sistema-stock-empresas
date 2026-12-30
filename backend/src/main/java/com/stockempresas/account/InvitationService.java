package com.stockempresas.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.mail.Mailer;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PageRequestFactory;

/** Hashing a password and sending a mail are slow, so both are done without a transaction. */
@Service
class InvitationService {

	private static final Logger log = LoggerFactory.getLogger(InvitationService.class);

	private static final PageRequestFactory PAGES = new PageRequestFactory(Sort.Order.asc("email"),
			Sort.Order.asc("expiresAt"));

	private static final int TOKEN_BYTES = 32;

	private final UserInvitationRepository invitations;

	private final AppUserRepository users;

	private final CompanyRepository companies;

	private final RegistrationService registrations;

	private final PasswordEncoder passwords;

	private final TransactionTemplate transaction;

	private final Mailer mailer;

	private final Clock clock;

	private final String webUrl;

	/** Its own, and not the one of the registration: anyone could use that one to stop an invitation. */
	private final MailRequestLimit limit;

	private final SecureRandom random = new SecureRandom();

	InvitationService(UserInvitationRepository invitations, AppUserRepository users, CompanyRepository companies,
			RegistrationService registrations, PasswordEncoder passwords, TransactionTemplate transaction, Mailer mailer,
			Clock clock, @Value("${app.web-url}") String webUrl) {
		this.invitations = invitations;
		this.users = users;
		this.companies = companies;
		this.registrations = registrations;
		this.passwords = passwords;
		this.transaction = transaction;
		this.mailer = mailer;
		this.clock = clock;
		this.webUrl = webUrl;
		this.limit = new MailRequestLimit(clock);
	}

	@PreAuthorize("hasRole('ADMIN')")
	@Transactional(readOnly = true)
	Page<UserInvitation> list(SignedInUser user, PageQuery page) {
		return invitations.findAllPending(user.companyId(), PAGES.create(page));
	}

	/**
	 * The mail goes after the commit: if it fails (503), the invitation stays and inviting again renews it.
	 * Too many to one address is a 429.
	 */
	@PreAuthorize("hasRole('ADMIN')")
	void invite(SignedInUser user, InvitationRequest request) {
		String email = request.email();
		// Per company: anyone can register one, and it must not stop the invitations of another.
		String limitKey = user.companyId() + " " + email;
		Instant counted = limit.take(limitKey);
		String token = newToken();
		try {
			transaction.executeWithoutResult(status -> store(user, request, hash(token)));
		}
		catch (RuntimeException notStored) {
			// It sent no mail, so whoever tries again does not have to wait.
			limit.giveBack(limitKey, counted);
			throw notStored;
		}
		log.info("Invitation stored. companyId={} by={}", user.companyId(), user.id());
		// Fixed texts: with a name in them, anyone could use them to write to other people.
		if (users.findWithCompanyByEmail(email).filter(InvitationService::stays).isPresent()) {
			mailer.send(email, "Ya tenés una cuenta", """
					Te quisieron invitar a una empresa con este mail, que ya tiene una cuenta.
					Tu cuenta no cambió, y no hace falta que hagas nada.
					""");
		}
		else {
			// The browser does not send what goes after the #, so the token stays out of the logs of the server.
			mailer.send(email, "Te invitaron a una empresa", """
					Para crear tu cuenta, abrí este enlace y elegí tu contraseña:
					%s/invitation#token=%s
					Vence en 48 horas y sirve una sola vez. Si no lo esperabas, no hace falta que hagas nada.
					""".formatted(webUrl, token));
		}
	}

	/** Every reason answers the same: 404 INVALID_INVITATION. */
	UserInvitation check(String token) {
		return invitations.findByTokenHash(hash(token))
			.filter(this::works)
			.filter(invitation -> users.findWithCompanyByEmail(invitation.email()).filter(InvitationService::stays).isEmpty())
			.orElseThrow(InvitationService::invalid);
	}

	/** Checks before hashing the password: a made up token must not cost that work. */
	void accept(AcceptInvitationRequest request) {
		UserInvitation found = check(request.token());
		String passwordHash = passwords.encode(request.password());
		Long userId = transaction.execute(status -> createPerson(found, request, passwordHash));
		log.info("Invitation accepted. userId={}", userId);
	}

	/**
	 * Everything is checked again: while hashing or waiting, the invitation may have been used or renewed, and
	 * the email may have got an account. The company goes before the people, as in UserService. It is also
	 * locked because whoever invited could lose the role meanwhile.
	 */
	private Long createPerson(UserInvitation found, AcceptInvitationRequest request, String passwordHash) {
		users.waitForOtherRegistrationsOf(found.email());
		Company company = companies.findByIdForUpdate(found.company().id());
		UserInvitation invitation = invitations.findByTokenHashForUpdate(hash(request.token()))
			.filter(this::works)
			.orElseThrow(InvitationService::invalid);
		Optional<AppUser> account = users.findByEmailForUpdate(invitation.email());
		companies.findUnconfirmedForUpdate(account.stream().toList());
		if (account.filter(InvitationService::stays).isPresent()) {
			throw invalid();
		}
		account.ifPresent(unconfirmed -> registrations.delete(List.of(unconfirmed)));

		Instant now = clock.instant();
		AppUser person = new AppUser(company, request.name(), invitation.email(), request.phone(), passwordHash,
				invitation.role(), now);
		// The link arrived there.
		person.confirmEmail(now);
		invitation.use(now);
		return users.save(person).id();
	}

	/** An administrator who left must not come back with an invitation to another email of theirs. */
	private boolean works(UserInvitation invitation) {
		return invitation.pendingAt(clock.instant())
				&& users.isActiveAdministrator(invitation.invitedBy(), invitation.company().id());
	}

	/** One without confirming does not count: anyone can register with the email of someone else. */
	private static boolean stays(AppUser account) {
		return !account.waitsForConfirmation();
	}

	private static BusinessException invalid() {
		return new BusinessException(ErrorCode.INVALID_INVITATION);
	}

	/**
	 * Locks the company first, as UserService does: two equal invitations end in one row. While waiting,
	 * whoever invites may have lost the role, or the company may have been suspended.
	 */
	private void store(SignedInUser user, InvitationRequest request, String tokenHash) {
		Company company = companies.findByIdForUpdate(user.companyId());
		if (!users.isActiveAdministrator(user.id(), user.companyId())) {
			throw new BusinessException(ErrorCode.NOT_ALLOWED);
		}
		UserInvitation invitation = invitations.findPending(user.companyId(), request.email())
			.orElseGet(() -> new UserInvitation(company, request.email()));
		invitation.renew(request.newRole(), tokenHash, user.id(), clock.instant());
		invitations.save(invitation);
	}

	private String newToken() {
		byte[] token = new byte[TOKEN_BYTES];
		random.nextBytes(token);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(token);
	}

	/** A plain hash is enough: nobody can guess 32 random bytes. */
	private static String hash(String token) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
