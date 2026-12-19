package com.navan.billingservice.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

class ListTransactionTests extends TransactionApiTest {

	@Test
	void pagesInTheDatabaseWithFullTransactions() {
		for (String name : List.of("flight", "hotel", "rail", "trip-fee", "agent-call-fee")) {
			post(fixture(name));
		}

		JsonNode page = client.get()
				.uri("/transactions")
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();

		assertThat(page.get("limit").asInt()).isEqualTo(50);
		assertThat(page.get("offset").asInt()).isZero();
		assertThat(page.get("total").asInt()).isEqualTo(5);
		assertThat(page.get("items")).hasSize(5);
		assertThat(externalIds(page)).containsExactly("rail-3001", "htl-2001", "fee-4002", "flt-1001", "fee-4001");

		JsonNode first = page.get("items").get(0);
		JsonNode stored = client.get()
				.uri("/transactions/{id}", first.get("id").asString())
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertSameDocument(stored, first);
	}

	@Test
	void appliesLimitAndOffsetWithoutChangingTheTotal() {
		post(fixture("trip-fee"));
		post(fixture("flight"));

		JsonNode page = client.get()
				.uri(builder -> builder.path("/transactions").queryParam("limit", 1).queryParam("offset", 1).build())
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();

		assertThat(page.get("limit").asInt()).isEqualTo(1);
		assertThat(page.get("offset").asInt()).isEqualTo(1);
		assertThat(page.get("total").asInt()).isEqualTo(2);
		assertThat(page.get("items")).hasSize(1);
		assertThat(page.get("items").get(0).get("external_id").asString()).isEqualTo("fee-4001");
	}

	@Test
	void rejectsLimitAndOffsetOutsideThePageBounds() {
		expectPageStatus("/transactions", "limit", 0);
		expectPageStatus("/transactions", "limit", 1000);
		expectPageStatus("/transactions", "limit", 101);
		expectPageStatus("/transactions", "offset", -1);
		client.get()
				.uri(builder -> builder.path("/transactions").queryParam("limit", "abc").build())
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.error").isEqualTo("invalid_request");
	}

	private List<String> externalIds(JsonNode page) {
		JsonNode items = page.get("items");
		return java.util.stream.IntStream.range(0, items.size())
				.mapToObj(index -> items.get(index).get("external_id").asString())
				.toList();
	}

	private void expectPageStatus(String path, String name, int value) {
		client.get()
				.uri(builder -> builder.path(path).queryParam(name, value).build())
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.error").isEqualTo("invalid_request");
	}

}
