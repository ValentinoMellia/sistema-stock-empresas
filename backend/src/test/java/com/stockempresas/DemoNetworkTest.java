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
	void keepsTheFirstNetworkAndTheKioskInIt() {
		assertThat(jdbc.queryForList("""
				SELECT concat_ws('|', owner.name, n.name, member.name, m.status, m.since IS NOT NULL)
				FROM network n JOIN company owner ON owner.id = n.company_id
				LEFT JOIN network_member m ON m.network_id = n.id
				LEFT JOIN company member ON member.id = m.company_id
				WHERE member.cuit = '30710000022' AND owner.cuit = '30710000014'
				""", String.class))
				.containsExactly("Distribuidora del Centro|Avisos del Centro|Kiosco La Esquina|ACTIVE|t");
	}

	@Test
	void doesNotBringBackAKioskThatWasTakenOut() {
		jdbc.update("DELETE FROM network_member");

		runTheScript();

		assertThat(jdbc.queryForObject("SELECT count(*) FROM network_member", Long.class)).isZero();
	}

	// As when accepting: what was already there is not news.
	@Test
	void theKioskHasSeenTheNoticesThatThereWereWhenItEntered() {
		jdbc.update("DELETE FROM network_member");
		jdbc.update("DELETE FROM network");

		runTheScript();

		var last = jdbc.queryForObject("""
				SELECT max(c.id) FROM catalog_change c JOIN company o ON o.id = c.company_id WHERE o.cuit = '30710000014'
				""", Long.class);
		assertThat(last).isPositive();
		assertThat(jdbc.queryForList("SELECT last_seen_id FROM network_member", Long.class)).containsExactly(last);
	}

	// Flyway skips an unchanged repeatable script, so the second run has to be done by hand.
	@Test
	void runningTheScriptAgainLeavesTheSameRows() {
		var networks = jdbc.queryForList("SELECT * FROM network");
		var members = jdbc.queryForList("SELECT * FROM network_member");
		assertThat(members).hasSize(11);

		runTheScript();

		assertThat(jdbc.queryForList("SELECT * FROM network")).isEqualTo(networks);
		assertThat(jdbc.queryForList("SELECT * FROM network_member")).isEqualTo(members);
	}

	private void runTheScript() {
		new ResourceDatabasePopulator(new ClassPathResource("db/demo/R__demo_network.sql")).execute(dataSource);
	}

}
