package com.navan.billingservice.transaction;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class GetTransactionTests extends TransactionApiTest {

	@Test
	void returnsTheStoredTransaction() {
		for (String name : java.util.List.of("flight", "hotel", "rail", "trip-fee", "agent-call-fee")) {
			JsonNode created = post(fixture(name));
			JsonNode loaded = client.get()
					.uri("/transactions/{id}", created.get("id").asString())
					.exchange()
					.expectStatus().isOk()
					.expectBody(JsonNode.class)
					.returnResult()
					.getResponseBody();
			assertSameDocument(created, loaded);
		}
	}

	@Test
	void returnsNotFoundWhenTheTransactionDoesNotExist() {
		client.get()
				.uri("/transactions/{id}", UUID.randomUUID())
				.exchange()
				.expectStatus().isNotFound()
				.expectBody()
				.jsonPath("$.error").isEqualTo("not_found");
	}

}
