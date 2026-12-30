package com.stockempresas.account;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** The account that administers the platform. Empty values create none. */
@ConfigurationProperties("app.platform-admin")
record PlatformAdminProperties(String email, String password) {

	/** The password must not end in a log. */
	@Override
	public String toString() {
		return "PlatformAdminProperties[hidden]";
	}

}
