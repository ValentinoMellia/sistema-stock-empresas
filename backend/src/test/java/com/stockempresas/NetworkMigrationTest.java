package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NetworkMigrationTest extends AbstractMigrationTest {

	Long companyId;
	Long networkId;

	@BeforeEach
	void insertNetwork() {
		companyId = insertCompany("20111111112");
		networkId = jdbc.queryForObject(
				"INSERT INTO network (company_id, name) VALUES (?, 'Avisos') RETURNING id", Long.class, companyId);
	}

	// V5 creates the last tables and V8 takes one away: the whole model is checked here.
	@Test
	void migrationsCreateExactlyTheModelTablesOnAnEmptyDatabase() {
		assertThat(jdbc.queryForList("""
				SELECT table_name FROM information_schema.tables
				WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
				""", String.class))
				.containsExactlyInAnyOrder("company", "app_user", "user_invitation",
						"product", "stock_movement", "catalog_change",
						"shipment", "shipment_line", "shipment_event", "shipment_count",
						"purchase", "purchase_line", "purchase_event",
						"network", "network_member");
		assertThat(jdbc.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class))
				.containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
	}

	@Test
	void rejectsASecondNetworkOfTheSameCompany() {
		assertRejected("network_company_id_key",
				"INSERT INTO network (company_id, name) VALUES (?, 'Otra')", companyId);
	}

	@Test
	void rejectsAnActiveMemberWithoutADate() {
		Long memberId = insertCompany("20222222223");

		assertRejected("active_with_date",
				"INSERT INTO network_member (network_id, company_id, status) VALUES (?, ?, 'ACTIVE')",
				networkId, memberId);
	}

}
