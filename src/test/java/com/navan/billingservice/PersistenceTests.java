package com.navan.billingservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import com.navan.billingservice.transaction.TransactionApiTest;

import tools.jackson.databind.JsonNode;

class PersistenceTests extends TransactionApiTest {

	@Test
	void dataSurvivesANewApplicationContext() throws Exception {
		JsonNode created = post(request("transactions/flight"));
		String transactionId = created.get("id").asString();
		client.post()
				.uri("/invoices")
				.contentType(MediaType.APPLICATION_JSON)
				.body(objectMapper.createObjectNode().put("transaction_id", transactionId))
				.exchange()
				.expectStatus().isCreated();

		try (ConfigurableApplicationContext restarted = application(jdbcUrl())) {
			JdbcTemplate fresh = restarted.getBean(JdbcTemplate.class);
			Integer transactions = fresh.queryForObject(
					"select count(*) from transactions where id = ?::uuid",
					Integer.class,
					transactionId);
			Integer invoices = fresh.queryForObject("select count(*) from invoices", Integer.class);
			assertThat(transactions).isEqualTo(1);
			assertThat(invoices).isEqualTo(1);
			assertThat(fresh.queryForObject("select total from transactions", java.math.BigDecimal.class))
					.isEqualByComparingTo("220.00");
		}
	}

	@Test
	void flywayValidatesACleanDatabase() throws Exception {
		DataSource dataSource = jdbcTemplate.getDataSource();
		assertThat(dataSource).isNotNull();
		try (Connection connection = dataSource.getConnection()) {
			connection.setAutoCommit(true);
			connection.createStatement().execute("DROP DATABASE IF EXISTS billing_clean");
			connection.createStatement().execute("CREATE DATABASE billing_clean");
			String cleanUrl = jdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/billing_clean$1");
			try (ConfigurableApplicationContext clean = application(cleanUrl)) {
				assertThat(clean.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
				JdbcTemplate fresh = clean.getBean(JdbcTemplate.class);
				Integer versions = fresh.queryForObject(
						"""
						select count(*) from flyway_schema_history
						where version in ('1', '2') and success = true
						""",
						Integer.class);
				Integer checks = fresh.queryForObject(
						"""
						select count(*) from pg_constraint
						where conname in ('transactions_currency_check', 'invoices_currency_check')
						""",
						Integer.class);
				assertThat(versions).isEqualTo(2);
				assertThat(checks).isEqualTo(2);
			}
			connection.createStatement().execute("DROP DATABASE IF EXISTS billing_clean");
		}
	}

	private ConfigurableApplicationContext application(String url) {
		return new SpringApplicationBuilder(BillingServiceApplication.class)
				.run(
						"--spring.datasource.url=" + url,
						"--spring.datasource.username=test",
						"--spring.datasource.password=test",
						"--server.port=0",
						"--spring.devtools.restart.enabled=false");
	}

	private String jdbcUrl() throws Exception {
		DataSource dataSource = jdbcTemplate.getDataSource();
		assertThat(dataSource).isNotNull();
		try (Connection connection = dataSource.getConnection()) {
			return connection.getMetaData().getURL();
		}
	}

}
