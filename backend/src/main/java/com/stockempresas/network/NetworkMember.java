package com.stockempresas.network;

import java.time.Instant;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;

import org.springframework.data.domain.Persistable;

/**
 * A company in a network: one row for each pair, whatever happens to the invitation.
 * It is Persistable because its id is given: without it, saving a new one would read the row
 * first and overwrite the one that another transaction has just inserted.
 */
@Entity
class NetworkMember implements Persistable<NetworkMember.Key> {

	@Embeddable
	record Key(Long networkId, Long companyId) {
	}

	@EmbeddedId
	private Key id;

	@Enumerated(EnumType.STRING)
	private MemberStatus status;

	private Instant invitedAt;

	/** Since when it is a member. Null while it is not. */
	private Instant since;

	@Transient
	private boolean stored;

	protected NetworkMember() {
	}

	NetworkMember(Long networkId, Long companyId, Instant now) {
		this.id = new Key(networkId, companyId);
		this.status = MemberStatus.INVITED;
		this.invitedAt = now;
	}

	/** Returns false if it is already invited or a member. */
	boolean inviteAgain(Instant now) {
		if (status == MemberStatus.INVITED || status == MemberStatus.ACTIVE) {
			return false;
		}
		status = MemberStatus.INVITED;
		invitedAt = now;
		since = null;
		return true;
	}

	MemberStatus status() {
		return status;
	}

	Long networkId() {
		return id.networkId();
	}

	Long companyId() {
		return id.companyId();
	}

	/** Null while it is not a member. */
	Instant since() {
		return since;
	}

	@Override
	public Key getId() {
		return id;
	}

	@Override
	public boolean isNew() {
		return !stored;
	}

	@PostLoad
	@PostPersist
	void markStored() {
		stored = true;
	}

}
