package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.account.CompanyDirectory.CompanySummary;

class CompanyDirectoryTest extends AbstractApiTest {

	@Autowired
	private CompanyDirectory directory;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@Test
	void givesTheDataOfAnActiveAndOfASuspendedCompany() {
		Long kiosk = insertCompany("Kiosco Norte", "30111111111");
		jdbc.update("""
				UPDATE company SET type = 'RETAILER', sells_to_companies = false, suspended_at = now(),
				suspension_reason = 'Falta de pago' WHERE id = ?
				""", kiosk);

		assertThat(directory.summariesOf(List.of(companyId, kiosk))).isEqualTo(Map.of(
				companyId, new CompanySummary("Distribuidora de prueba", CompanyType.DISTRIBUTOR, true, false),
				kiosk, new CompanySummary("Kiosco Norte", CompanyType.RETAILER, false, true)));
	}

	@Test
	void leavesOutAnIdThatDoesNotExist() {
		assertThat(directory.summariesOf(List.of(companyId, 999_999L))).containsOnlyKeys(companyId);
	}

	@Test
	void usesOneQueryForOneAndForFiftyCompanies() {
		var ids = new ArrayList<>(List.of(companyId));

		assertThat(queries(ids)).isEqualTo(1);

		for (int number = 2; number <= 50; number++) {
			ids.add(insertCompany("Mayorista " + number, "3000000" + (1000 + number)));
		}

		assertThat(queries(ids)).isEqualTo(1);
	}

	@Test
	void doesNotAskTheDatabaseForAnEmptyList() {
		assertThat(queries(List.of())).isZero();
	}

	@Test
	void findsTheIdsByAPartOfTheNameSuspendedOnesIncluded() {
		Long north = insertCompany("Kiosco Norte", "30111111111");
		Long south = insertCompany("KIOSCO Sur", "30222222222");
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", south);

		assertThat(directory.idsByName("kiosco")).containsExactlyInAnyOrder(north, south);
		assertThat(directory.idsByName("o Nor")).containsExactly(north);
		assertThat(directory.idsByName("Almacén")).isEmpty();
	}

	@Test
	void searchesTheWildcardsAsText() {
		Long off = insertCompany("100% Fresco_SA", "30111111111");

		assertThat(directory.idsByName("%")).containsExactly(off);
		assertThat(directory.idsByName("_")).containsExactly(off);
	}

	/** The statements that Hibernate prepares to answer for these ids. */
	private long queries(List<Long> ids) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(directory.summariesOf(ids)).hasSize(ids.size());
		return statistics.getPrepareStatementCount();
	}

}
