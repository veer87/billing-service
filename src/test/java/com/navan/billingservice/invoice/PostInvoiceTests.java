package com.navan.billingservice.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.navan.billingservice.transaction.TransactionApiTest;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class PostInvoiceTests extends TransactionApiTest {

	@Test
	void snapshotsAllSeedTransactionsWithStoredTotalAndRollups() {
		List<JsonNode> sources = createSeedTransactions();
		JsonNode created = postInvoice(idsOf(sources));

		assertThat(created.get("currency").asString()).isEqualTo("EUR");
		assertThat(created.get("total").decimalValue()).isEqualByComparingTo("685.70");
		assertThat(created.get("created_at").asString()).isEqualTo(created.get("updated_at").asString());
		assertThat(created.get("transactions")).hasSize(5);
		for (int position = 0; position < sources.size(); position++) {
			assertSnapshot(created.get("transactions").get(position), sources.get(position), position);
		}
		assertRollups(created);
		assertThat(created.get("transactions").get(1).get("metadata").get("extras").get(0).get("amount").decimalValue())
				.isEqualByComparingTo("18.00");
		assertThat(created.get("fee_rollups").toString()).doesNotContain("Breakfast");

		UUID invoiceId = UUID.fromString(created.get("id").asString());
		assertThat(count("invoice_transaction_snapshots")).isEqualTo(5);
		assertThat(count("invoice_tax_lines")).isEqualTo(2);
		assertThat(count("invoice_fee_lines")).isEqualTo(2);
		assertThat(storedTotal(invoiceId)).isEqualByComparingTo("685.7000");

		JsonNode fetched = getInvoice(invoiceId);
		assertSameDocument(created, fetched);
	}

	@Test
	void groupsCopiedLinesWithTheSameNameAndRate() {
		JsonNode first = post(fixture("flight"));
		ObjectNode secondBody = (ObjectNode) fixture("flight");
		secondBody.put("external_id", "flt-1002");
		JsonNode second = post(secondBody);

		JsonNode created = postInvoice(idsOf(List.of(first, second)));

		assertThat(created.get("total").decimalValue()).isEqualByComparingTo("440.00");
		assertThat(created.get("tax_rollups")).hasSize(1);
		assertThat(created.get("tax_rollups").get(0).get("name").asString()).isEqualTo("Airport tax");
		assertThat(created.get("tax_rollups").get(0).has("rate")).isFalse();
		assertThat(created.get("tax_rollups").get(0).get("amount").decimalValue()).isEqualByComparingTo("30.00");
		assertThat(created.get("fee_rollups")).hasSize(1);
		assertThat(created.get("fee_rollups").get(0).get("name").asString()).isEqualTo("YQ");
		assertThat(created.get("fee_rollups").get(0).get("amount").decimalValue()).isEqualByComparingTo("50.00");
	}

	@Test
	void acceptsASingleTransactionId() {
		JsonNode flight = post(fixture("flight"));
		ObjectNode body = objectMapper.createObjectNode();
		body.put("transaction_id", flight.get("id").asString());

		JsonNode created = postInvoice(body);

		assertThat(created.get("total").decimalValue()).isEqualByComparingTo("220.00");
		assertThat(created.get("transactions")).hasSize(1);
		assertSnapshot(created.get("transactions").get(0), flight, 0);
	}

	@Test
	void rejectsEmptyBothOrNeitherMemberFields() {
		JsonNode flight = post(fixture("flight"));
		ObjectNode both = objectMapper.createObjectNode();
		both.put("transaction_id", flight.get("id").asString());
		both.putArray("transaction_ids").add(flight.get("id").asString());
		ObjectNode emptyList = objectMapper.createObjectNode();
		emptyList.putArray("transaction_ids");

		expectInvoiceStatus(objectMapper.createObjectNode(), 400, "invalid_request");
		expectInvoiceStatus(emptyList, 400, "invalid_request");
		expectInvoiceStatus(both, 400, "invalid_request");
		assertThat(count("invoices")).isZero();
	}

	@Test
	void rejectsARepeatedTransactionId() {
		UUID id = UUID.randomUUID();
		expectInvoiceStatus(invoiceIds(id, id), 409, "duplicate_transaction_id");
		assertThat(count("invoices")).isZero();
	}

	@Test
	void rejectsAMissingTransactionId() {
		JsonNode flight = post(fixture("flight"));
		expectInvoiceStatus(
				invoiceIds(UUID.fromString(flight.get("id").asString()), UUID.randomUUID()),
				404,
				"not_found");
		assertThat(count("invoices")).isZero();
	}

	@Test
	void rejectsMixedCurrencies() {
		JsonNode flight = post(fixture("flight"));
		ObjectNode usd = (ObjectNode) fixture("rail");
		usd.put("external_id", "rail-usd");
		usd.put("currency", "USD");
		JsonNode rail = post(usd);

		expectInvoiceStatus(idsOf(List.of(flight, rail)), 409, "mixed_currency");
		assertThat(count("invoices")).isZero();
		assertThat(count("invoice_transaction_snapshots")).isZero();
	}

	private List<JsonNode> createSeedTransactions() {
		return List.of("flight", "hotel", "rail", "trip-fee", "agent-call-fee").stream()
				.map(name -> post(fixture(name)))
				.toList();
	}

	private ObjectNode invoiceIds(UUID... ids) {
		ObjectNode body = objectMapper.createObjectNode();
		ArrayNode array = body.putArray("transaction_ids");
		for (UUID id : ids) {
			array.add(id.toString());
		}
		return body;
	}

	private JsonNode idsOf(List<JsonNode> transactions) {
		ObjectNode body = objectMapper.createObjectNode();
		ArrayNode ids = body.putArray("transaction_ids");
		transactions.forEach(transaction -> ids.add(transaction.get("id").asString()));
		return body;
	}

	private JsonNode postInvoice(JsonNode body) {
		return client.post()
				.uri("/invoices")
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.exchange()
				.expectStatus().isCreated()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
	}

	private JsonNode getInvoice(UUID id) {
		return client.get()
				.uri("/invoices/{id}", id)
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
	}

	private void expectInvoiceStatus(JsonNode body, int status, String error) {
		client.post()
				.uri("/invoices")
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.exchange()
				.expectStatus().isEqualTo(status)
				.expectBody()
				.jsonPath("$.error").isEqualTo(error);
	}

	private void assertSnapshot(JsonNode snapshot, JsonNode source, int position) {
		assertThat(snapshot.get("transaction_id").asString()).isEqualTo(source.get("id").asString());
		assertThat(snapshot.get("position").asInt()).isEqualTo(position);
		assertThat(snapshot.get("type").asString()).isEqualTo(source.get("type").asString());
		assertThat(snapshot.get("total").decimalValue()).isEqualByComparingTo(source.get("total").decimalValue());
		assertThat(snapshot.has("external_id")).isFalse();
		assertThat(snapshot.has("occurred_at")).isFalse();
		assertSameDocument(source.get("tax_lines"), snapshot.get("tax_lines"));
		assertSameDocument(source.get("fee_lines"), snapshot.get("fee_lines"));
		assertSameDocument(source.get("metadata"), snapshot.get("metadata"));
	}

	private void assertRollups(JsonNode invoice) {
		JsonNode taxes = invoice.get("tax_rollups");
		assertThat(taxes).hasSize(2);
		assertThat(taxes.get(0).get("name").asString()).isEqualTo("Airport tax");
		assertThat(taxes.get(0).has("rate")).isFalse();
		assertThat(taxes.get(0).get("amount").decimalValue()).isEqualByComparingTo("15.00");
		assertThat(taxes.get(1).get("name").asString()).isEqualTo("VAT");
		assertThat(taxes.get(1).get("rate").decimalValue()).isEqualByComparingTo("0.07");
		assertThat(taxes.get(1).get("amount").decimalValue()).isEqualByComparingTo("21.70");

		JsonNode fees = invoice.get("fee_rollups");
		assertThat(fees).hasSize(2);
		assertThat(fees.get(0).get("name").asString()).isEqualTo("YQ");
		assertThat(fees.get(0).get("amount").decimalValue()).isEqualByComparingTo("25.00");
		assertThat(fees.get(1).get("name").asString()).isEqualTo("Booking fee");
		assertThat(fees.get(1).get("amount").decimalValue()).isEqualByComparingTo("4.00");
	}

	private int count(String table) {
		Integer count = jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
		return count == null ? 0 : count;
	}

	private BigDecimal storedTotal(UUID invoiceId) {
		return jdbcTemplate.queryForObject("select total from invoices where id = ?", BigDecimal.class, invoiceId);
	}

}
