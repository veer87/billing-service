package com.navan.billingservice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.navan.billingservice.support.PostgresTestConfiguration;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
class BillingServiceApplicationTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void contextLoadsAndFlywayAppliesSchema() {
		Integer applied = jdbcTemplate.queryForObject(
				"""
				select count(*) from flyway_schema_history
				where version in ('1', '2') and success = true
				""",
				Integer.class);
		assertThat(applied).isEqualTo(2);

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
