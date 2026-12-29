package com.stockempresas.account;

import java.util.Map;

import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.stockempresas.AbstractApiTest;

// Every subclass shares one context.
@Import(AbstractAccountTest.ActionsPerRole.class)
abstract class AbstractAccountTest extends AbstractApiTest {

	@MockitoSpyBean
	PasswordEncoder passwords;

	void suspendCompany() {
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", companyId);
	}

	Map<String, Object> attempts() {
		return jdbc.queryForMap("SELECT failed_attempts, locked_until FROM app_user WHERE id = ?", userId);
	}

	/** One action per role, without depending on the operations of other modules. */
	@RestController
	static class ActionsPerRole {

		@GetMapping("/test/supervisor")
		@PreAuthorize("hasRole('SUPERVISOR')")
		void supervisor() {
		}

		@GetMapping("/test/operator")
		@PreAuthorize("hasRole('OPERATOR')")
		void operator() {
		}

	}

}
