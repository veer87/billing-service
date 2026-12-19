package com.navan.billingservice.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

class PostTransactionTests extends TransactionApiTest {

	@LocalServerPort
	int port;

	@Test
	void createsEachTransactionType() {
		for (String name : List.of("flight", "hotel", "rail", "trip-fee", "agent-call-fee")) {
			JsonNode request = fixture(name);
			JsonNode created = post(request);

			assertThat(created.get("id").asString()).isNotBlank();
			assertThat(UUID.fromString(created.get("id").asString())).isNotNull();
			assertThat(created.get("type").asString()).isEqualTo(request.get("type").asString());
			assertThat(created.get("external_id").asString()).isEqualTo(request.get("external_id").asString());
			assertThat(created.get("currency").asString()).isEqualTo("EUR");
			assertThat(created.get("total").decimalValue()).isEqualByComparingTo(request.get("total").decimalValue());
			assertThat(created.get("created_at").asString()).isEqualTo(created.get("updated_at").asString());
			assertSameDocument(request.get("tax_lines"), created.get("tax_lines"));
			assertSameDocument(request.get("fee_lines"), created.get("fee_lines"));
			assertSameDocument(request.get("metadata"), created.get("metadata"));
		}
	}

	@Test
	void keepsHotelExtraAmountAndAdditionalAddressFields() {
		JsonNode created = post(fixture("hotel"));

		assertThat(created.get("metadata").get("address").get("postal_code").asString()).isEqualTo("75001");
		assertThat(created.get("metadata").get("extras").get(0).get("amount").decimalValue())
				.isEqualByComparingTo("18.00");
		assertThat(created.get("fee_lines")).isEmpty();
	}

	@Test
	void duplicateExternalIdReturnsExistingIdAndLeavesStoredRowUnchanged() {
		JsonNode created = post(fixture("flight"));
		String id = created.get("id").asString();

		client.post()
				.uri("/transactions")
				.contentType(MediaType.APPLICATION_JSON)
				.body(fixture("flight-duplicate"))
				.exchange()
				.expectStatus().isEqualTo(409)
				.expectBody()
				.jsonPath("$.error").isEqualTo("duplicate_external_id")
				.jsonPath("$.existing_id").isEqualTo(id);

		JsonNode stored = client.get()
				.uri("/transactions/{id}", id)
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(stored.get("metadata").get("coupons").get(0).get("flight_number").asString()).isEqualTo("EI152");
		assertThat(stored.get("total").decimalValue()).isEqualByComparingTo("220.00");
		assertThat(jdbcTemplate.queryForObject("select count(*) from transactions", Integer.class)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("select count(*) from transaction_tax_lines", Integer.class)).isEqualTo(1);
	}

	@Test
	void concurrentPostsWithTheSameExternalIdStoreOneTransaction() throws Exception {
		String original = objectMapper.writeValueAsString(fixture("flight"));
		String duplicate = objectMapper.writeValueAsString(fixture("flight-duplicate"));
		CountDownLatch start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			Future<HttpResponse<String>> first = executor.submit(() -> postRaw(original, start));
			Future<HttpResponse<String>> second = executor.submit(() -> postRaw(duplicate, start));
			start.countDown();
			List<HttpResponse<String>> responses = new ArrayList<>();
			responses.add(first.get());
			responses.add(second.get());

			assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 409);
			String createdId = responses.stream()
					.filter(response -> response.statusCode() == 201)
					.map(response -> objectMapper.readTree(response.body()).get("id").asString())
					.findFirst()
					.orElseThrow();
			String existingId = responses.stream()
					.filter(response -> response.statusCode() == 409)
					.map(response -> objectMapper.readTree(response.body()).get("existing_id").asString())
					.findFirst()
					.orElseThrow();
			assertThat(existingId).isEqualTo(createdId);
		}
		assertThat(jdbcTemplate.queryForObject("select count(*) from transactions", Integer.class)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("select count(*) from transaction_tax_lines", Integer.class)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("select count(*) from transaction_fee_lines", Integer.class)).isEqualTo(1);
	}

	@Test
	void rejectsUnknownTypeEmptyMetadataAndUnknownFeeKind() {
		ObjectNode unknownType = (ObjectNode) fixture("flight").deepCopy();
		unknownType.put("external_id", "bad-type");
		unknownType.put("type", "car");
		expectInvalid(unknownType);

		ObjectNode emptyMetadata = (ObjectNode) fixture("flight").deepCopy();
		emptyMetadata.put("external_id", "bad-metadata");
		emptyMetadata.set("metadata", objectMapper.createObjectNode());
		expectInvalid(emptyMetadata);

		ObjectNode unknownFee = (ObjectNode) fixture("trip-fee").deepCopy();
		unknownFee.put("external_id", "bad-fee");
		((ObjectNode) unknownFee.get("metadata")).put("fee_kind", "late_fee");
		expectInvalid(unknownFee);

		assertThat(jdbcTemplate.queryForObject("select count(*) from transactions", Integer.class)).isZero();
	}

	private void expectInvalid(JsonNode body) {
		client.post()
				.uri("/transactions")
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody()
				.jsonPath("$.error").isEqualTo("invalid_request");
	}

	private HttpResponse<String> postRaw(String json, CountDownLatch start) throws Exception {
		start.await();
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/transactions"))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(json))
				.build();
		return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
	}

}
