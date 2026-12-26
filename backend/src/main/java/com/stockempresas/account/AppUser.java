package com.stockempresas.account;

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

	boolean emailConfirmed() {
		return emailConfirmedAt != null;
	}

	boolean companySuspended() {
		return company != null && company.suspended();
	}

	SignedInUser toSignedInUser() {
		return company == null ? new SignedInUser(id, name, role, null, null, false)
				: new SignedInUser(id, name, role, company.id(), company.name(), company.sellsToCompanies());
	}

}
