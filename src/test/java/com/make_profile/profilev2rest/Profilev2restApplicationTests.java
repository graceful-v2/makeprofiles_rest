package com.make_profile.profilev2rest;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;

import com.make_profile.configuration.EnvironmentConfigService;

@SpringBootTest(properties = {
	"spring.datasource.url=jdbc:mysql://127.0.0.1:1/makeprofiles_context_test",
	"spring.datasource.username=fixture",
	"spring.datasource.password=fixture",
	"spring.jpa.database-platform=org.hibernate.dialect.MySQLDialect",
	"spring.jpa.properties.hibernate.temp.use_jdbc_metadata_defaults=false",
	"MAKEPROFILES_JWT_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
	"MAKEPROFILES_GOOGLE_CLIENT_ID=fixture",
	"MAKEPROFILES_GOOGLE_CLIENT_SECRET=fixture",
	"MAKEPROFILES_LEGACY_PDF_LISTENER_ENABLED=false",
	"makeprofiles.pdf-worker-enabled=false",
	"makeprofiles.jobs-enabled=false",
	"MAKEPROFILES_PAYMENTS_ENABLED=false",
	"MAKEPROFILES_CAREER_AI_KEY="
})
class Profilev2restApplicationTests {
	// Startup normally reads provider credentials from the configured database.
	@MockBean
	private EnvironmentConfigService environmentConfigService;

	@Test
	void contextLoads() {
	}

}
