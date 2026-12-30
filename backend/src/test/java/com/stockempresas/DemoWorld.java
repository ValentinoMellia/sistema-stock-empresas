package com.stockempresas;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/** What the demo tests share: running the world scripts again and reading every table they write. */
final class DemoWorld {

	private static final List<String> TABLES = List.of("company", "app_user", "user_invitation", "product",
			"stock_movement", "catalog_change", "purchase", "purchase_line", "purchase_event", "shipment",
			"shipment_line", "shipment_event", "shipment_count", "network", "network_member");

	private DemoWorld() {
	}

	/** Flyway skips an unchanged repeatable script, so a second run has to be done by hand. */
	static void runAll(DataSource dataSource) {
		run(dataSource, 1, 5);
	}

	static void run(DataSource dataSource, int firstPart, int lastPart) {
		try {
			var scripts = new PathMatchingResourcePatternResolver().getResources("classpath:db/demo/R__demo_world_*.sql");
			Arrays.sort(scripts, (a, b) -> a.getFilename().compareTo(b.getFilename()));
			for (var script : Arrays.asList(scripts).subList(firstPart - 1, lastPart)) {
				var populator = new ResourceDatabasePopulator(new ClassPathResource("db/demo/" + script.getFilename()));
				// The DO blocks have semicolons inside: the whole file goes as one statement.
				populator.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
				populator.execute(dataSource);
			}
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	static Map<String, Object> snapshot(JdbcTemplate jdbc) {
		return TABLES.stream()
				.collect(Collectors.toMap(table -> table,
						table -> jdbc.queryForList("SELECT * FROM " + table + " t ORDER BY t::text")));
	}

}
