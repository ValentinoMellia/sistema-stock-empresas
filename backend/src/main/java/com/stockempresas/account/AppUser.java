package com.stockempresas.account;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;

@Entity
class AppUser {

	/** Without confirming, an account keeps the CUIT this long. Then another company can take it. */
	private static final Duration UNCONFIRMED_LIFETIME = Duration.ofHours(24);

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "app_user_seq")
	@SequenceGenerator(name = "app_user_seq", sequenceName = "app_user_seq", allocationSize = 50)
	private Long id;

	/** Null only for the platform administrator. */
	@ManyToOne(fetch = FetchType.LAZY)
	private Company company;

	private String name;

	private String email;

	private String phone;

	private String passwordHash;

	/** Null if they never changed it. What was opened before it is closed. */
	private Instant passwordChangedAt;

	@Enumerated(EnumType.STRING)
	private Role role;

	private Instant emailConfirmedAt;

	/** Signing in also asks for a code. The database only allows it with the email confirmed. */
	private boolean twoFactor;

	private int failedAttempts;

	private Instant lockedUntil;

	private boolean active;

	private Instant createdAt;

	protected AppUser() {
	}

	/** Active, but it cannot sign in until the email is confirmed. */
	AppUser(Company company, String name, String email, String phone, String passwordHash, Role role,
			Instant now) {
		this.company = company;
		this.name = name;
		this.email = email;
		this.phone = phone;
		this.passwordHash = passwordHash;
		this.role = role;
		this.active = true;
		this.createdAt = now;
	}

	Long id() {
		return id;
	}

	Company company() {
		return company;
	}

	boolean worksAt(Long companyId) {
		return company != null && company.id().equals(companyId);
	}

	String name() {
		return name;
	}

	String email() {
		return email;
	}

	String passwordHash() {
		return passwordHash;
	}

	/** The date without the digits that PostgreSQL does not store: it is compared with what is read later. */
	void changePassword(String newHash, Instant now) {
		passwordHash = newHash;
		passwordChangedAt = now.truncatedTo(ChronoUnit.MICROS);
	}

	/** Whether the password is still the one of whoever had this date. */
	boolean samePasswordSince(Instant changedAt) {
		return Objects.equals(passwordChangedAt, changedAt);
	}

	Role role() {
		return role;
	}

	boolean active() {
		return active;
	}

	void changeRole(Role newRole) {
		role = newRole;
	}

	void deactivate() {
		active = false;
	}

	boolean canKeepWorking() {
		return active && !companySuspended();
	}

	boolean canResetPassword() {
		return canKeepWorking() && emailConfirmed();
	}

	boolean emailConfirmed() {
		return emailConfirmedAt != null;
	}

	/** Another registration can replace it, and it can ask for more codes. */
	boolean waitsForConfirmation() {
		return !emailConfirmed() && !companySuspended();
	}

	boolean expiredAt(Instant now) {
		return waitsForConfirmation() && !now.isBefore(createdAt.plus(UNCONFIRMED_LIFETIME));
	}

	void confirmEmail(Instant now) {
		emailConfirmedAt = now;
	}

	boolean twoFactor() {
		return twoFactor;
	}

	void turnTwoFactor(boolean enabled) {
		twoFactor = enabled;
	}

	boolean companySuspended() {
		return company != null && company.suspended();
	}

	/** How long this person still has to wait, or zero. */
	Duration waitAt(Instant now) {
		return new FailedAttempts(failedAttempts, lockedUntil).waitAt(now);
	}

	void recordFailure(Instant now, LockoutProperties lockout) {
		FailedAttempts counted = new FailedAttempts(failedAttempts, lockedUntil).oneMore(now, lockout);
		failedAttempts = counted.count();
		lockedUntil = counted.lockedUntil();
	}

	void forgetFailures() {
		failedAttempts = 0;
		lockedUntil = null;
	}

	SignedInUser toSignedInUser() {
		return company == null ? new SignedInUser(id, name, role, null, null, false, twoFactor, passwordChangedAt)
				: new SignedInUser(id, name, role, company.id(), company.name(), company.sellsToCompanies(),
						twoFactor, passwordChangedAt);
	}

}
