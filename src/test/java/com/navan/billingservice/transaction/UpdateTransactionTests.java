package com.navan.billingservice.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

class UpdateTransactionTests extends TransactionApiTest {

	@Test
	void patchesOnlyPresentFields() {
		JsonNode created = post(fixture("flight"));
		String id = created.get("id").asString();
		ObjectNode patch = objectMapper.createObjectNode();
		patch.put("total", 230.00);
		patch.putArray("tax_lines");

		JsonNode updated = patchTransaction(id, patch);

		assertThat(updated.get("total").decimalValue()).isEqualByComparingTo("230.00");
		assertThat(updated.get("tax_lines")).isEmpty();
		assertThat(updated.get("external_id").asString()).isEqualTo("flt-1001");
		assertThat(updated.get("type").asString()).isEqualTo("flight");
		assertThat(updated.get("currency").asString()).isEqualTo("EUR");
		assertSameDocument(created.get("fee_lines"), updated.get("fee_lines"));
		assertSameDocument(created.get("metadata"), updated.get("metadata"));
		assertThat(updated.get("created_at").asString()).isEqualTo(created.get("created_at").asString());
	}

	@Test
	void replacesMetadataAndFeeLinesWhenPresent() {
		JsonNode created = post(fixture("flight"));
		ObjectNode metadata = (ObjectNode) objectMapper.readTree(objectMapper.writeValueAsString(created.get("metadata")));
		metadata.put("origin", "SNN");
		ObjectNode patch = objectMapper.createObjectNode();
		patch.set("metadata", metadata);
		ObjectNode fee = patch.putArray("fee_lines").addObject();
		fee.put("name", "Seat");
		fee.put("amount", 12.00);

		JsonNode updated = patchTransaction(created.get("id").asString(), patch);

		assertThat(updated.get("metadata").get("origin").asString()).isEqualTo("SNN");
		assertThat(updated.get("fee_lines")).hasSize(1);
		assertThat(updated.get("fee_lines").get(0).get("name").asString()).isEqualTo("Seat");
		assertSameDocument(created.get("tax_lines"), updated.get("tax_lines"));
	}

	@Test
	void emptyPatchLeavesTheStoredRow() {
		JsonNode created = post(fixture("hotel"));
		JsonNode updated = patchTransaction(created.get("id").asString(), objectMapper.createObjectNode());
		assertSameDocument(created, updated);
	}

	@Test
	void rejectsTypeExternalIdAndInvalidLinesWithoutWriting() {
		JsonNode created = post(fixture("flight"));
		String id = created.get("id").asString();

		expectPatch(id, objectMapper.createObjectNode().put("type", "hotel"), 400, "invalid_request");
		expectPatch(id, objectMapper.createObjectNode().put("external_id", "other"), 400, "invalid_request");
		expectPatch(id, objectMapper.createObjectNode().put("currency", "US"), 400, "invalid_request");
		expectPatch(id, objectMapper.createObjectNode().put("currency", "E1R"), 400, "invalid_request");
		expectPatch(id, objectMapper.createObjectNode().put("total", new BigDecimal("220.001")), 400, "invalid_request");
		ObjectNode badLines = objectMapper.createObjectNode();
		badLines.putArray("tax_lines").addObject().put("amount", 1);

		expectPatch(id, badLines, 400, "invalid_request");
		JsonNode stored = getTransaction(id);
		assertThat(stored.get("total").decimalValue()).isEqualByComparingTo("220.00");
		assertThat(stored.get("currency").asString()).isEqualTo("EUR");
		assertThat(stored.get("tax_lines")).hasSize(1);
	}

	@Test
	void storesAPatchedCurrencyInUppercase() {
		JsonNode created = post(fixture("flight"));
		JsonNode updated = patchTransaction(created.get("id").asString(), objectMapper.createObjectNode().put("currency", "usd"));
		assertThat(updated.get("currency").asString()).isEqualTo("USD");
	}

	@Test
	void billedTransactionCannotBePatchedOrDeleted() {
		JsonNode created = post(fixture("flight"));
		String id = created.get("id").asString();
		invoice(id);

		expectPatch(id, objectMapper.createObjectNode().put("total", 999), 409, "billed_transaction");
		client.delete()
				.uri("/transactions/{id}", id)
				.exchange()
				.expectStatus().isEqualTo(409)
				.expectBody()
				.jsonPath("$.error").isEqualTo("billed_transaction");

		assertThat(getTransaction(id).get("total").decimalValue()).isEqualByComparingTo("220.00");
		assertThat(count("transaction_tax_lines")).isEqualTo(1);
	}

	@Test
	void deletesAnUnbilledTransactionAndItsLines() {
		JsonNode created = post(fixture("flight"));
		String id = created.get("id").asString();

		client.delete()
				.uri("/transactions/{id}", id)
				.exchange()
				.expectStatus().isNoContent()
				.expectBody().isEmpty();

		client.get()
				.uri("/transactions/{id}", id)
				.exchange()
				.expectStatus().isNotFound();
		assertThat(count("transactions")).isZero();
		assertThat(count("transaction_tax_lines")).isZero();
		assertThat(count("transaction_fee_lines")).isZero();
	}

	@Test
	void missingTransactionPatchAndDeleteReturnNotFound() {
		String id = UUID.randomUUID().toString();
		expectPatch(id, objectMapper.createObjectNode().put("total", 1), 404, "not_found");
		client.delete()
				.uri("/transactions/{id}", id)
				.exchange()
				.expectStatus().isNotFound()
				.expectBody()
				.jsonPath("$.error").isEqualTo("not_found");
	}

	private JsonNode patchTransaction(String id, JsonNode body) {
		return client.patch()
				.uri("/transactions/{id}", id)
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
				.uri("/transactions/{id}", id)
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.exchange()
				.expectStatus().isEqualTo(status)
				.expectBody()
				.jsonPath("$.error").isEqualTo(error);
	}

	private JsonNode getTransaction(String id) {
		return client.get()
				.uri("/transactions/{id}", id)
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
	}

	private void invoice(String transactionId) {
		ObjectNode body = objectMapper.createObjectNode();
		body.put("transaction_id", transactionId);
		client.post()
				.uri("/invoices")
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.exchange()
				.expectStatus().isCreated();
	}

	private int count(String table) {
		Integer count = jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
		return count == null ? 0 : count;
	}

}
