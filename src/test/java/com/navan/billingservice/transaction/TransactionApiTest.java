package com.navan.billingservice.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collection;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.navan.billingservice.support.PostgresTestConfiguration;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(PostgresTestConfiguration.class)
public abstract class TransactionApiTest {

	@Autowired
	protected RestTestClient client;

	@Autowired
	protected JdbcTemplate jdbcTemplate;

	@Autowired
	protected ObjectMapper objectMapper;

	@BeforeEach
	void truncateTables() {
		jdbcTemplate.execute("""
				TRUNCATE TABLE
				    invoice_tax_lines,
				    invoice_fee_lines,
				    invoice_transaction_snapshots,
				    invoices,
				    transaction_tax_lines,
				    transaction_fee_lines,
				    transactions
				""");
	}

	protected JsonNode fixture(String name) {
		return objectMapper.readTree(getClass().getResourceAsStream("/fixtures/" + name + ".json"));
	}

	protected JsonNode post(JsonNode body) {
		return client.post()
				.uri("/transactions")
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.exchange()
				.expectStatus().isCreated()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
	}

	protected void assertSameDocument(JsonNode expected, JsonNode actual) {
		if (expected == null || expected.isNull()) {
			assertThat(actual == null || actual.isNull()).isTrue();
			return;
		}
		if (expected.isNumber()) {
			assertThat(actual.isNumber()).isTrue();
			assertThat(actual.decimalValue()).isEqualByComparingTo(expected.decimalValue());
			return;
		}
		if (expected.isObject()) {
			assertThat(actual.isObject()).isTrue();
			Collection<String> names = expected.propertyNames();
			assertThat(actual.propertyNames()).containsExactlyInAnyOrderElementsOf(names);
			for (String name : names) {
				assertSameDocument(expected.get(name), actual.get(name));
			}
			return;
		}
		if (expected.isArray()) {
			assertThat(actual.isArray()).isTrue();
			assertThat(actual.size()).isEqualTo(expected.size());
			for (int index = 0; index < expected.size(); index++) {
				assertSameDocument(expected.get(index), actual.get(index));
			}
			return;
		}
		assertThat(actual).isEqualTo(expected);
	}

}
