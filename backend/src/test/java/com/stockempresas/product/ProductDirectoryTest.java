package com.stockempresas.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.stockempresas.AbstractApiTest;

class ProductDirectoryTest extends AbstractApiTest {

	@Autowired
	private ProductDirectory directory;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@Test
	void givesTheNamesOfTheProductsOfThatCompanyOnly() {
		Long other = insertCompany("Kiosco Norte", "30111111111");
		insertProduct(companyId, "A", "Gaseosa", "2000000000015");
		insertProduct(other, "B", "Coca grande", "2000000000015");
		insertProduct(other, "C", "Papas", "2000000000039");

		assertThat(directory.namesByBarcode(companyId, Arrays.asList("2000000000015", "2000000000039", null)))
			.isEqualTo(Map.of("2000000000015", "Gaseosa"));
	}

	@Test
	void usesOneQueryForAllTheCodesAndNoneWithoutThem() {
		insertProduct(companyId, "A", "Gaseosa", "2000000000015");
		insertProduct(companyId, "B", "Papas", "2000000000039");

		assertThat(queries(List.of("2000000000015", "2000000000039"))).isEqualTo(1);
		assertThat(queries(List.of())).isZero();
		assertThat(queries(Arrays.asList(null, null))).isZero();
	}

	private long queries(List<String> barcodes) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		directory.namesByBarcode(companyId, barcodes);
		return statistics.getPrepareStatementCount();
	}

	private void insertProduct(Long company, String code, String name, String barcode) {
		jdbc.update("INSERT INTO product (company_id, code, name, barcode, stock) VALUES (?, ?, ?, ?, 0)", company, code,
				name, barcode);
	}

}
