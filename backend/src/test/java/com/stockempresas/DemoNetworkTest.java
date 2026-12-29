package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("demo")
class DemoNetworkTest extends AbstractMigrationTest {

	@Autowired
	DataSource dataSource;

	// The grocery stays outside, so there is someone to invite.
	@Test
	void loadsTheNetworkOfTheDistributorWithTheKioskAsItsOnlyMember() {
		assertThat(jdbc.queryForList("""
				SELECT concat_ws('|', owner.name, n.name, member.name, m.status, m.since IS NOT NULL)
				FROM network n JOIN company owner ON owner.id = n.company_id
				LEFT JOIN network_member m ON m.network_id = n.id
				LEFT JOIN company member ON member.id = m.company_id
				""", String.class))
				.containsExactly("Distribuidora del Centro|Avisos del Centro|Kiosco La Esquina|ACTIVE|t");
	}

	// Flyway skips an unchanged repeatable script, so the second run has to be done by hand.
	@Test
	void runningTheScriptAgainLeavesTheSameRows() {
		var networks = jdbc.queryForList("SELECT * FROM network");
		var members = jdbc.queryForList("SELECT * FROM network_member");
		assertThat(members).hasSize(1);

		new ResourceDatabasePopulator(new ClassPathResource("db/demo/R__demo_network.sql")).execute(dataSource);

		assertThat(jdbc.queryForList("SELECT * FROM network")).isEqualTo(networks);
		assertThat(jdbc.queryForList("SELECT * FROM network_member")).isEqualTo(members);
	}

}
