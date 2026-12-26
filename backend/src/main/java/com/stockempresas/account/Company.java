package com.stockempresas.account;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

@Entity
class Company {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "company_seq")
	@SequenceGenerator(name = "company_seq", sequenceName = "company_seq", allocationSize = 50)
	private Long id;

	private String name;

	private boolean sellsToCompanies;

	private Instant suspendedAt;

	private String suspensionReason;

	protected Company() {
	}

	Long id() {
		return id;
	}

	String name() {
		return name;
	}

	boolean sellsToCompanies() {
		return sellsToCompanies;
	}

	boolean suspended() {
		return suspendedAt != null;
	}

	String suspensionReason() {
		return suspensionReason;
	}

}
