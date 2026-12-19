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

class GetInvoiceTests extends TransactionApiTest {

	@Test
	void missingInvoiceReturnsNotFound() {
		client.get()
				.uri("/invoices/{id}", UUID.randomUUID())
				.exchange()
				.expectStatus().isNotFound()
				.expectBody()
				.jsonPath("$.error").isEqualTo("not_found");
	}

	@Test
	void laterTransactionEditDoesNotChangeTheSnapshot() {
		JsonNode flight = post(fixture("flight"));
		ObjectNode body = objectMapper.createObjectNode();
		ArrayNode ids = body.putArray("transaction_ids");
		ids.add(flight.get("id").asString());
		for (String name : List.of("hotel", "rail", "trip-fee", "agent-call-fee")) {
			ids.add(post(fixture(name)).get("id").asString());
		}
		JsonNode created = client.post()
				.uri("/invoices")
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.exchange()
				.expectStatus().isCreated()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();

		jdbcTemplate.update(
				"update transactions set total = ? where id = ?",
				new BigDecimal("999.0000"),
				UUID.fromString(flight.get("id").asString()));

		JsonNode invoice = client.get()
				.uri("/invoices/{id}", created.get("id").asString())
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(invoice.get("currency").asString()).isEqualTo("EUR");
		assertThat(invoice.get("total").decimalValue()).isEqualByComparingTo("685.70");
		assertThat(invoice.get("transactions").get(0).get("total").decimalValue()).isEqualByComparingTo("220.00");
		assertThat(invoice.get("transactions").get(0).get("metadata").get("coupons").get(0).get("flight_number").asString())
				.isEqualTo("EI152");

		JsonNode live = client.get()
				.uri("/transactions/{id}", flight.get("id").asString())
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(live.get("total").decimalValue()).isEqualByComparingTo("999.00");
	}

}
