package com.stockempresas.account;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
class Company {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "company_seq")
	@SequenceGenerator(name = "company_seq", sequenceName = "company_seq", allocationSize = 50)
	private Long id;

	private String name;

	@JdbcTypeCode(SqlTypes.CHAR)
	private String cuit;

	@Enumerated(EnumType.STRING)
	private CompanyType type;

	private boolean sellsToCompanies;

	private boolean delivers;

	private Instant suspendedAt;

	private String suspensionReason;

	protected Company() {
	}

	Company(String name, String cuit, CompanyType type) {
		this.name = name;
		this.cuit = cuit;
		this.type = type;
		this.sellsToCompanies = type.startsSelling();
	}

	void changeSettings(CompanyType type, boolean sellsToCompanies, boolean delivers) {
		this.type = type;
		this.sellsToCompanies = sellsToCompanies;
		this.delivers = delivers;
	}

	Long id() {
		return id;
	}

	String name() {
		return name;
	}

	CompanyType type() {
		return type;
	}

	boolean delivers() {
		return delivers;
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
