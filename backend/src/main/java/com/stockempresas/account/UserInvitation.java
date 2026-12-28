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

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One pending row per company and email. Only the hash of the token is stored: the token travels in the mail. */
@Entity
class UserInvitation {

	private static final Duration LIFETIME = Duration.ofHours(48);

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "user_invitation_seq")
	@SequenceGenerator(name = "user_invitation_seq", sequenceName = "user_invitation_seq", allocationSize = 50)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY)
	private Company company;

	private String email;

	@Enumerated(EnumType.STRING)
	private Role role;

	@JdbcTypeCode(SqlTypes.CHAR)
	private String tokenHash;

	/** The id is enough: AppUserRepository answers if that person is still an administrator. */
	private Long invitedBy;

	private Instant expiresAt;

	private Instant usedAt;

	protected UserInvitation() {
	}

	/** It has to be renewed before saving it. */
	UserInvitation(Company company, String email) {
		this.company = company;
		this.email = email;
	}

	/** The previous token stops working. */
	void renew(Role role, String tokenHash, Long invitedBy, Instant now) {
		this.role = role;
		this.tokenHash = tokenHash;
		this.invitedBy = invitedBy;
		this.expiresAt = now.plus(LIFETIME);
	}

	boolean pendingAt(Instant now) {
		return usedAt == null && now.isBefore(expiresAt);
	}

	void use(Instant now) {
		usedAt = now;
	}

	Company company() {
		return company;
	}

	String email() {
		return email;
	}

	Role role() {
		return role;
	}

	Long invitedBy() {
		return invitedBy;
	}

	Instant expiresAt() {
		return expiresAt;
	}

}
