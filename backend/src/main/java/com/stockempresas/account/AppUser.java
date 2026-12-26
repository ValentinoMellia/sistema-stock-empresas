package com.stockempresas.account;

import java.time.Duration;
import java.time.Instant;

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

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "app_user_seq")
	@SequenceGenerator(name = "app_user_seq", sequenceName = "app_user_seq", allocationSize = 50)
	private Long id;

	/** Null only for the platform administrator. */
	@ManyToOne(fetch = FetchType.LAZY)
	private Company company;

	private String name;

	private String email;

	private String passwordHash;

	@Enumerated(EnumType.STRING)
	private Role role;

	private Instant emailConfirmedAt;

	private int failedAttempts;

	private Instant lockedUntil;

	private boolean active;

	protected AppUser() {
	}

	Long id() {
		return id;
	}

	Company company() {
		return company;
	}

	String passwordHash() {
		return passwordHash;
	}

	boolean active() {
		return active;
	}

	boolean canKeepWorking() {
		return active && !companySuspended();
	}

	boolean emailConfirmed() {
		return emailConfirmedAt != null;
	}

	boolean companySuspended() {
		return company != null && company.suspended();
	}

	/** How long this person still has to wait, or zero. */
	Duration waitAt(Instant now) {
		return lockedUntil == null || !lockedUntil.isAfter(now) ? Duration.ZERO : Duration.between(now, lockedUntil);
	}

	void recordFailure(Instant now, LockoutProperties lockout) {
		failedAttempts++;
		Duration wait = lockout.waitAfter(failedAttempts);
		lockedUntil = wait.isZero() ? null : now.plus(wait);
	}

	void forgetFailures() {
		failedAttempts = 0;
		lockedUntil = null;
	}

	SignedInUser toSignedInUser() {
		return company == null ? new SignedInUser(id, name, role, null, null, false)
				: new SignedInUser(id, name, role, company.id(), company.name(), company.sellsToCompanies());
	}

}
