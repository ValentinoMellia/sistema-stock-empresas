package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

// Same configuration in every subclass, so Spring shares one context and one container.
// Each test is rolled back, so inserted rows never reach other tests.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
abstract class AbstractMigrationTest {

	@Autowired
	JdbcTemplate jdbc;

	Long insertCompany(String cuit) {
		return jdbc.queryForObject("""
				INSERT INTO company (name, cuit, type, sells_to_companies)
				VALUES ('Empresa de prueba', ?, 'DISTRIBUTOR', true) RETURNING id
				""", Long.class, cuit);
	}

	Long insertUser(Long companyId, String email) {
		return jdbc.queryForObject("""
				INSERT INTO app_user (company_id, name, email, phone, password_hash, role)
				VALUES (?, 'Ana Prueba', ?, '3510000000', 'hash', 'ADMIN') RETURNING id
				""", Long.class, companyId, email);
	}

	Long insertProduct(Long companyId, String code) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, stock)
				VALUES (?, ?, 'Gaseosa', 10) RETURNING id
				""", Long.class, companyId, code);
	}

	void assertRejected(String constraint, String sql, Object... args) {
		assertThatThrownBy(() -> jdbc.update(sql, args))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining(constraint);
	}

}
