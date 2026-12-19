package com.navan.billingservice.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.navan.billingservice.transaction.TransactionApiTest;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

class UpdateInvoiceTests extends TransactionApiTest {

	@Test
	void replacesSnapshotsAndKeepsTheInvoiceId() {
		JsonNode flight = post(fixture("flight"));
		JsonNode hotel = post(fixture("hotel"));
		JsonNode created = invoiceIds(flight.get("id").asString(), hotel.get("id").asString());
		stamp(created.get("id").asString(), Instant.parse("2026-01-01T00:00:00Z"));

		JsonNode replaced = patchInvoice(created.get("id").asString(), invoiceBody(hotel.get("id").asString()));

		assertThat(replaced.get("id").asString()).isEqualTo(created.get("id").asString());
		assertThat(replaced.get("created_at").asString()).isEqualTo("2026-01-01T00:00:00Z");
		assertThat(replaced.get("updated_at").asString()).isNotEqualTo("2026-01-01T00:00:00Z");
		assertThat(replaced.get("total").decimalValue()).isEqualByComparingTo("331.70");
		assertThat(replaced.get("transactions")).hasSize(1);
		assertThat(replaced.get("transactions").get(0).get("transaction_id").asString()).isEqualTo(hotel.get("id").asString());
		assertThat(replaced.get("transactions").get(0).get("position").asInt()).isZero();
		assertThat(count("invoice_transaction_snapshots")).isEqualTo(1);
		assertThat(count("invoice_tax_lines")).isEqualTo(1);
		assertThat(count("invoice_fee_lines")).isZero();
	}

	@Test
	void failedPatchLeavesThePreviousSnapshots() {
		JsonNode flight = post(fixture("flight"));
		JsonNode created = invoiceIds(flight.get("id").asString());
		ObjectNode missing = objectMapper.createObjectNode();
		missing.putArray("transaction_ids").add(UUID.randomUUID().toString());
		ObjectNode repeated = objectMapper.createObjectNode();
		repeated.putArray("transaction_ids").add(flight.get("id").asString()).add(flight.get("id").asString());
		ObjectNode usdBody = (ObjectNode) fixture("rail");
		usdBody.put("external_id", "rail-usd");
		usdBody.put("currency", "USD");
		JsonNode usd = post(usdBody);
		ObjectNode mixed = objectMapper.createObjectNode();
		mixed.putArray("transaction_ids").add(flight.get("id").asString()).add(usd.get("id").asString());

		expectPatch(created.get("id").asString(), missing, 404, "not_found");
		expectPatch(created.get("id").asString(), repeated, 409, "duplicate_transaction_id");
		expectPatch(created.get("id").asString(), mixed, 409, "mixed_currency");
		expectPatch(created.get("id").asString(), objectMapper.createObjectNode(), 400, "invalid_request");

		JsonNode stored = getInvoice(created.get("id").asString());
		assertThat(stored.get("total").decimalValue()).isEqualByComparingTo("220.00");
		assertThat(stored.get("transactions")).hasSize(1);
		assertThat(stored.get("transactions").get(0).get("transaction_id").asString()).isEqualTo(flight.get("id").asString());
		assertThat(count("invoice_transaction_snapshots")).isEqualTo(1);
	}

	@Test
	void deleteRemovesTheInvoiceAndFreesItsTransaction() {
		JsonNode flight = post(fixture("flight"));
		JsonNode hotel = post(fixture("hotel"));
		JsonNode first = invoiceIds(flight.get("id").asString());
		JsonNode second = invoiceIds(flight.get("id").asString());

		deleteInvoice(first.get("id").asString());
		expectTransactionPatch(flight.get("id").asString(), 409);

		deleteInvoice(second.get("id").asString());
		client.get()
				.uri("/invoices/{id}", second.get("id").asString())
				.exchange()
				.expectStatus().isNotFound();
		assertThat(count("invoices")).isZero();
		assertThat(count("invoice_transaction_snapshots")).isZero();
		assertThat(count("transactions")).isEqualTo(2);

		JsonNode patched = client.patch()
				.uri("/transactions/{id}", flight.get("id").asString())
				.contentType(MediaType.APPLICATION_JSON)
				.body(objectMapper.createObjectNode().put("total", 10))
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(patched.get("total").decimalValue()).isEqualByComparingTo("10.00");

		JsonNode both = invoiceIds(flight.get("id").asString(), hotel.get("id").asString());
		patchInvoice(both.get("id").asString(), invoiceBody(hotel.get("id").asString()));
		JsonNode freed = client.patch()
				.uri("/transactions/{id}", flight.get("id").asString())
				.contentType(MediaType.APPLICATION_JSON)
				.body(objectMapper.createObjectNode().put("total", 11))
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(freed.get("total").decimalValue()).isEqualByComparingTo("11.00");
		expectTransactionPatch(hotel.get("id").asString(), 409);
	}

	@Test
	void missingInvoicePatchAndDeleteReturnNotFound() {
		String id = UUID.randomUUID().toString();
		expectPatch(id, invoiceBody(UUID.randomUUID().toString()), 404, "not_found");
		client.delete()
				.uri("/invoices/{id}", id)
				.exchange()
				.expectStatus().isNotFound()
				.expectBody()
				.jsonPath("$.error").isEqualTo("not_found");
	}

	private JsonNode invoiceIds(String... transactionIds) {
		ObjectNode body = objectMapper.createObjectNode();
		var ids = body.putArray("transaction_ids");
		for (String transactionId : transactionIds) {
			ids.add(transactionId);
		}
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

	private ObjectNode invoiceBody(String transactionId) {
		ObjectNode body = objectMapper.createObjectNode();
		body.putArray("transaction_ids").add(transactionId);
		return body;
	}

	private JsonNode patchInvoice(String id, JsonNode body) {
		return client.patch()
				.uri("/invoices/{id}", id)
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
	}

	private void expectPatch(String id, JsonNode body, int status, String error) {
		client.patch()
				.uri("/invoices/{id}", id)
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.exchange()
				.expectStatus().isEqualTo(status)
				.expectBody()
				.jsonPath("$.error").isEqualTo(error);
	}

	private void expectTransactionPatch(String id, int status) {
		client.patch()
				.uri("/transactions/{id}", id)
				.contentType(MediaType.APPLICATION_JSON)
				.body(objectMapper.createObjectNode().put("total", 9))
				.exchange()
				.expectStatus().isEqualTo(status);
	}

	private JsonNode getInvoice(String id) {
		return client.get()
				.uri("/invoices/{id}", id)
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
	}

	private void deleteInvoice(String id) {
		client.delete()
				.uri("/invoices/{id}", id)
				.exchange()
				.expectStatus().isNoContent();
	}

	private void stamp(String invoiceId, Instant createdAt) {
		jdbcTemplate.update(
				"update invoices set created_at = ?, updated_at = ? where id = ?",
				Timestamp.from(createdAt),
				Timestamp.from(createdAt),
				UUID.fromString(invoiceId));
	}

	private int count(String table) {
		Integer count = jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
		return count == null ? 0 : count;
	}

}
