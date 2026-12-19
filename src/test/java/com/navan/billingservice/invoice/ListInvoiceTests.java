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

class ListInvoiceTests extends TransactionApiTest {

	@Test
	void pagesFullInvoicesByCreatedAt() {
		JsonNode older = invoice(post(fixture("flight")).get("id").asString());
		JsonNode newer = invoice(post(fixture("hotel")).get("id").asString());
		stamp(older.get("id").asString(), Instant.parse("2026-01-01T00:00:00Z"));
		stamp(newer.get("id").asString(), Instant.parse("2026-02-01T00:00:00Z"));

		JsonNode page = client.get()
				.uri("/invoices")
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();

		assertThat(page.get("limit").asInt()).isEqualTo(50);
		assertThat(page.get("offset").asInt()).isZero();
		assertThat(page.get("total").asInt()).isEqualTo(2);
		assertThat(page.get("items")).hasSize(2);
		assertThat(page.get("items").get(0).get("id").asString()).isEqualTo(newer.get("id").asString());
		assertThat(page.get("items").get(0).get("total").decimalValue()).isEqualByComparingTo("331.70");
		assertThat(page.get("items").get(0).get("tax_rollups").get(0).get("name").asString()).isEqualTo("VAT");
		assertThat(page.get("items").get(1).get("transactions").get(0).get("type").asString()).isEqualTo("flight");

		JsonNode firstPage = client.get()
				.uri(builder -> builder.path("/invoices").queryParam("limit", 1).queryParam("offset", 0).build())
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(firstPage.get("total").asInt()).isEqualTo(2);
		assertThat(firstPage.get("items")).hasSize(1);
		assertThat(firstPage.get("items").get(0).get("id").asString()).isEqualTo(newer.get("id").asString());
	}

	@Test
	void rejectsLimitOutsideTheAllowedRange() {
		for (int limit : new int[] { 0, 1000, 101 }) {
			client.get()
					.uri(builder -> builder.path("/invoices").queryParam("limit", limit).build())
					.exchange()
					.expectStatus().isBadRequest()
					.expectBody()
					.jsonPath("$.error").isEqualTo("invalid_request");
		}
		client.get()
				.uri(builder -> builder.path("/invoices").queryParam("offset", -1).build())
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.error").isEqualTo("invalid_request");
	}

	private JsonNode invoice(String transactionId) {
		ObjectNode body = objectMapper.createObjectNode();
		body.put("transaction_id", transactionId);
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

	private void stamp(String invoiceId, Instant createdAt) {
		jdbcTemplate.update(
				"update invoices set created_at = ?, updated_at = ? where id = ?",
				Timestamp.from(createdAt),
				Timestamp.from(createdAt),
				UUID.fromString(invoiceId));
	}

}
