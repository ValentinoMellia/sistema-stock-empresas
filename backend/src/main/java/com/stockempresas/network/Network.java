package com.stockempresas.network;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

/** The channel where a company gives its notices. Each company has at most one. */
@Entity
class Network {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "network_seq")
	@SequenceGenerator(name = "network_seq", sequenceName = "network_seq", allocationSize = 50)
	private Long id;

	private Long companyId;

	private String name;

	protected Network() {
	}

	Network(Long companyId, String name) {
		this.companyId = companyId;
		this.name = name;
	}

	Long id() {
		return id;
	}

	Long companyId() {
		return companyId;
	}

	String name() {
		return name;
	}

}
