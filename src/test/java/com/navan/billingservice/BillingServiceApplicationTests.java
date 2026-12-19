package com.navan.billingservice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
class BillingServiceApplicationTests {

	@TestConfiguration(proxyBeanMethods = false)
	static class PostgresTestConfiguration {

		@Bean
		@ServiceConnection
		PostgreSQLContainer postgresContainer() {
			return new PostgreSQLContainer("postgres:16");
		}
	}

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void contextLoadsAndFlywayAppliesSchema() {
		Integer applied = jdbcTemplate.queryForObject(
				"select count(*) from flyway_schema_history where version = '1' and success = true",
				Integer.class);
		assertThat(applied).isEqualTo(1);

		Integer tables = jdbcTemplate.queryForObject(
				"""
				select count(*) from information_schema.tables
				where table_schema = 'public'
				  and table_name in (
				    'transactions',
				    'transaction_tax_lines',
				    'transaction_fee_lines',
				    'invoices',
				    'invoice_transaction_snapshots',
				    'invoice_tax_lines',
				    'invoice_fee_lines'
				  )
				""",
				Integer.class);
		assertThat(tables).isEqualTo(7);
	}

}
