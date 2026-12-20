package com.navan.billingservice.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@Import(PostgresTestConfiguration.class)
public abstract class TransactionApiTest {

	private static final String GENERATED = "@generated";

	@Autowired
	protected RestTestClient client;

	@Autowired
	protected JdbcTemplate jdbcTemplate;

	@Autowired
	protected ObjectMapper objectMapper;

	@BeforeEach
	protected void truncateTables() {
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

	protected JsonNode request(String scenario) {
		return read(scenario + "/request.json");
	}

	protected JsonNode response(String scenario) {
		return read(scenario + "/response.json");
	}

	protected JsonNode bind(JsonNode template, Map<String, String> values) {
		return bindNode(template.deepCopy(), values);
	}

	protected void assertResponse(JsonNode actual, String scenario) {
		assertSameDocument(response(scenario), actual);
	}

	protected int count(String table) {
		Integer count = jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
		return count == null ? 0 : count;
	}

	protected void assertNoTransactionRows() {
		assertThat(count("transactions")).isZero();
		assertThat(count("transaction_tax_lines")).isZero();
		assertThat(count("transaction_fee_lines")).isZero();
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
		if (expected.isTextual() && GENERATED.equals(expected.asString())) {
			assertThat(actual).isNotNull();
			assertThat(actual.isNull()).isFalse();
			assertThat(actual.asString()).isNotBlank();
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

	private JsonNode read(String path) {
		InputStream stream = getClass().getResourceAsStream("/fixtures/" + path);
		if (stream == null) {
			throw new IllegalStateException("Missing fixture " + path);
		}
		return objectMapper.readTree(stream);
	}

	private JsonNode bindNode(JsonNode node, Map<String, String> values) {
		if (node.isTextual()) {
			String text = node.asString();
			for (Map.Entry<String, String> entry : values.entrySet()) {
				text = text.replace("{{" + entry.getKey() + "}}", entry.getValue());
			}
			return objectMapper.readTree(objectMapper.writeValueAsString(text));
		}
		if (node.isObject()) {
			ObjectNode object = (ObjectNode) node;
			List<String> names = new ArrayList<>();
			object.propertyNames().forEach(names::add);
			for (String name : names) {
				object.set(name, bindNode(object.get(name), values));
			}
			return object;
		}
		if (node.isArray()) {
			ArrayNode array = (ArrayNode) node;
			for (int index = 0; index < array.size(); index++) {
				array.set(index, bindNode(array.get(index), values));
			}
			return array;
		}
		return node;
	}

}
