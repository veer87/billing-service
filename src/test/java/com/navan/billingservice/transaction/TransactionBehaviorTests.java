package com.navan.billingservice.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URI;
import java.util.UUID;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

class TransactionBehaviorTests extends TransactionApiTest {

	private static final List<String> TRANSACTION_TYPES = List.of(
			"transactions/flight",
			"transactions/hotel",
			"transactions/rail",
			"transactions/trip-fee",
			"transactions/agent-call-fee");

	@LocalServerPort
	int port;

	@Test
	void createsAndRetrievesEachTransactionType() {
		for (String scenario : TRANSACTION_TYPES) {
			JsonNode created = post(request(scenario));
			assertThat(created.get("created_at").asString()).isEqualTo(created.get("updated_at").asString());
			assertResponse(created, scenario);

			JsonNode loaded = getTransaction(created.get("id").asString());
			assertResponse(loaded, scenario);
		}
	}

	@Test
	void duplicateExternalIdLeavesOneTransaction() throws Exception {
		JsonNode created = post(request("transactions/flight"));
		String id = created.get("id").asString();

		JsonNode conflict = client.post()
				.uri("/transactions")
				.contentType(MediaType.APPLICATION_JSON)
				.body(request("transactions/flight-duplicate"))
				.exchange()
				.expectStatus().isEqualTo(409)
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertResponse(conflict, "errors/duplicate-external-id");
		assertThat(conflict.get("existing_id").asString()).isEqualTo(id);
		assertResponse(getTransaction(id), "transactions/flight");
		assertStoredFlightIsTheOriginal();
		assertThat(count("transactions")).isEqualTo(1);
		assertThat(count("transaction_tax_lines")).isEqualTo(1);

		truncateTables();
		String original = objectMapper.writeValueAsString(request("transactions/flight"));
		String duplicate = objectMapper.writeValueAsString(request("transactions/flight-duplicate"));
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
			JsonNode winner = responses.stream()
					.filter(response -> response.statusCode() == 201)
					.map(response -> objectMapper.readTree(response.body()))
					.findFirst()
					.orElseThrow();
			assertThat(jdbcTemplate.queryForObject("select total from transactions", BigDecimal.class))
					.isEqualByComparingTo(winner.get("total").decimalValue());
			assertThat(storedCoupon()).isEqualTo(winner.get("metadata").get("coupons").get(0).get("flight_number").asString());
			assertThat(storedCoupon()).isIn("EI152", "EI999");
		}
		assertThat(count("transactions")).isEqualTo(1);
		assertThat(count("transaction_tax_lines")).isEqualTo(1);
		assertThat(count("transaction_fee_lines")).isEqualTo(1);
	}

	@Test
	void billedTransactionPatchAndDeleteLeaveTheRow() {
		JsonNode created = post(request("transactions/flight"));
		String id = created.get("id").asString();
		invoice(id);

		JsonNode patched = client.patch()
				.uri("/transactions/{id}", id)
				.contentType(MediaType.APPLICATION_JSON)
				.body(request("transactions/patch-total"))
				.exchange()
				.expectStatus().isEqualTo(409)
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertResponse(patched, "errors/billed-transaction");

		JsonNode deleted = client.delete()
				.uri("/transactions/{id}", id)
				.exchange()
				.expectStatus().isEqualTo(409)
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertResponse(deleted, "errors/billed-transaction");

		assertResponse(getTransaction(id), "transactions/flight");
		assertThat(count("transaction_tax_lines")).isEqualTo(1);
	}

	@Test
	void listsTransactionsByOccurredAtWithAStableTotal() {
		for (String scenario : List.of(
				"transactions/trip-fee",
				"transactions/flight",
				"transactions/agent-call-fee",
				"transactions/hotel",
				"transactions/rail")) {
			post(request(scenario));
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
		List<String> occurredAtOrder = List.of(
				"transactions/rail",
				"transactions/hotel",
				"transactions/agent-call-fee",
				"transactions/flight",
				"transactions/trip-fee");
		for (int index = 0; index < occurredAtOrder.size(); index++) {
			JsonNode item = page.get("items").get(index);
			assertResponse(item, occurredAtOrder.get(index));
			assertResponse(getTransaction(item.get("id").asString()), occurredAtOrder.get(index));
		}

		JsonNode second = client.get()
				.uri(builder -> builder.path("/transactions").queryParam("limit", 1).queryParam("offset", 1).build())
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(second.get("limit").asInt()).isEqualTo(1);
		assertThat(second.get("offset").asInt()).isEqualTo(1);
		assertThat(second.get("total").asInt()).isEqualTo(5);
		assertThat(second.get("items")).hasSize(1);
		assertResponse(second.get("items").get(0), "transactions/hotel");

		assertInvalidPage("limit", 0);
		assertInvalidPage("limit", 1000);
		assertInvalidPage("offset", -1);
	}

	@Test
	void rejectsInvalidTransactionsWithoutWritingRows() {
		assertRejected(flightWith("type", objectMapper.getNodeFactory().stringNode("car")));
		assertRejected(flightWith("total", objectMapper.getNodeFactory().numberNode(new BigDecimal("220.001"))));
		assertRejected(flightWith("currency", objectMapper.getNodeFactory().stringNode("US")));
		assertRejected(flightWith("currency", objectMapper.getNodeFactory().stringNode("US1")));
		assertRejected(flightWith("currency", objectMapper.getNodeFactory().numberNode(1)));
		ObjectNode emptyMetadata = flightWith("metadata", objectMapper.createObjectNode());
		assertRejected(emptyMetadata);
		ObjectNode missingOrigin = (ObjectNode) request("transactions/flight").deepCopy();
		((ObjectNode) missingOrigin.get("metadata")).remove("origin");
		assertRejected(missingOrigin);
		ObjectNode unknownFee = (ObjectNode) request("transactions/trip-fee").deepCopy();
		((ObjectNode) unknownFee.get("metadata")).put("fee_kind", "other");
		assertRejected(unknownFee);
	}

	@Test
	void storesAcceptedMoneyAtScaleTwoAndUppercasesCurrency() {
		for (String total : List.of("220", "220.0", "220.00")) {
			truncateTables();
			ObjectNode body = (ObjectNode) request("transactions/flight").deepCopy();
			body.put("total", new BigDecimal(total));
			JsonNode created = post(body);
			assertThat(created.get("total").decimalValue()).isEqualTo(new BigDecimal("220.00"));
			assertThat(jdbcTemplate.queryForObject("select total from transactions", BigDecimal.class))
					.isEqualByComparingTo("220.00");
			assertResponse(created, "transactions/flight");
		}

		truncateTables();
		ObjectNode usd = (ObjectNode) request("transactions/flight").deepCopy();
		usd.put("currency", "usd");
		JsonNode created = post(usd);
		assertThat(created.get("currency").asString()).isEqualTo("USD");
		assertThat(jdbcTemplate.queryForObject("select btrim(currency) from transactions", String.class)).isEqualTo("USD");
	}

	@Test
	void missingTransactionReturnsNotFound() {
		String id = UUID.randomUUID().toString();
		assertResponse(getStatus("/transactions/" + id, 404), "errors/not-found");
		assertResponse(send("PATCH", "/transactions/" + id, request("transactions/patch-total"), 404), "errors/not-found");
		assertResponse(send("DELETE", "/transactions/" + id, null, 404), "errors/not-found");
		assertNoTransactionRows();
	}

	@Test
	void patchUpdatesPresentFieldsAndReplacesSuppliedLineLists() {
		JsonNode created = post(request("transactions/flight"));
		String id = created.get("id").asString();

		ObjectNode scalars = objectMapper.createObjectNode();
		scalars.put("currency", "gbp");
		scalars.put("occurred_at", "2026-06-01T00:00:00Z");
		scalars.put("total", new BigDecimal("10.50"));
		JsonNode patched = send("PATCH", "/transactions/" + id, scalars, 200);
		assertThat(patched.get("currency").asString()).isEqualTo("GBP");
		assertThat(patched.get("occurred_at").asString()).isEqualTo("2026-06-01T00:00:00Z");
		assertThat(patched.get("total").decimalValue()).isEqualTo(new BigDecimal("10.50"));
		assertSameDocument(created.get("metadata"), patched.get("metadata"));
		assertSameDocument(created.get("tax_lines"), patched.get("tax_lines"));
		assertSameDocument(created.get("fee_lines"), patched.get("fee_lines"));

		ObjectNode clearTax = objectMapper.createObjectNode();
		clearTax.set("tax_lines", objectMapper.createArrayNode());
		JsonNode cleared = send("PATCH", "/transactions/" + id, clearTax, 200);
		assertThat(cleared.get("tax_lines")).isEmpty();
		assertSameDocument(created.get("fee_lines"), cleared.get("fee_lines"));
		assertThat(count("transaction_tax_lines")).isZero();
		assertThat(count("transaction_fee_lines")).isEqualTo(1);

		ObjectNode replaceFees = objectMapper.createObjectNode();
		var fees = objectMapper.createArrayNode();
		fees.addObject().put("name", "Service").put("amount", new BigDecimal("4.00"));
		replaceFees.set("fee_lines", fees);
		JsonNode replaced = send("PATCH", "/transactions/" + id, replaceFees, 200);
		assertThat(replaced.get("tax_lines")).isEmpty();
		assertThat(replaced.get("fee_lines")).hasSize(1);
		assertThat(replaced.get("fee_lines").get(0).get("name").asString()).isEqualTo("Service");
		assertThat(count("transaction_fee_lines")).isEqualTo(1);
	}

	@Test
	void invalidPatchWritesNothing() {
		JsonNode created = post(request("transactions/flight"));
		String id = created.get("id").asString();
		assertResponse(send("PATCH", "/transactions/" + id, objectMapper.createObjectNode().put("type", "hotel"), 400), "errors/invalid-request");
		assertResponse(send("PATCH", "/transactions/" + id, objectMapper.createObjectNode().put("external_id", "other"), 400), "errors/invalid-request");
		ObjectNode unknown = objectMapper.createObjectNode();
		unknown.set("metadata", objectMapper.createObjectNode().put("seat", "1A"));
		assertResponse(send("PATCH", "/transactions/" + id, unknown, 400), "errors/invalid-request");
		assertResponse(send("PATCH", "/transactions/" + id, objectMapper.createObjectNode().put("total", new BigDecimal("1.235")), 400), "errors/invalid-request");
		assertResponse(getTransaction(id), "transactions/flight");
		assertStoredFlightIsTheOriginal();
	}

	@Test
	void deleteRemovesAnUnbilledTransactionAndItsLines() {
		JsonNode created = post(request("transactions/flight"));
		send("DELETE", "/transactions/" + created.get("id").asString(), null, 204);
		assertNoTransactionRows();
	}

	@Test
	void transactionReferencedByTwoInvoicesStaysProtectedUntilBothAreRemoved() {
		JsonNode created = post(request("transactions/flight"));
		String id = created.get("id").asString();
		String firstInvoice = postInvoice(id).get("id").asString();
		String secondInvoice = postInvoice(id).get("id").asString();

		assertResponse(send("PATCH", "/transactions/" + id, request("transactions/patch-total"), 409), "errors/billed-transaction");
		assertResponse(send("DELETE", "/transactions/" + id, null, 409), "errors/billed-transaction");
		assertResponse(getTransaction(id), "transactions/flight");
		assertThat(count("invoice_transaction_snapshots")).isEqualTo(2);

		send("DELETE", "/invoices/" + firstInvoice, null, 204);
		assertResponse(send("PATCH", "/transactions/" + id, request("transactions/patch-total"), 409), "errors/billed-transaction");
		assertThat(count("invoice_transaction_snapshots")).isEqualTo(1);

		send("DELETE", "/invoices/" + secondInvoice, null, 204);
		JsonNode patched = send("PATCH", "/transactions/" + id, request("transactions/patch-total"), 200);
		assertThat(patched.get("total").decimalValue()).isEqualByComparingTo("999.00");
		send("DELETE", "/transactions/" + id, null, 204);
		assertNoTransactionRows();
	}

	@Test
	void lineInsertFailureRollsBackTheWholeTransaction() throws Exception {
		jdbcTemplate.execute("""
				CREATE OR REPLACE FUNCTION billing_test_fail_tax_line() RETURNS trigger AS $$
				BEGIN
				    RAISE EXCEPTION 'forced tax line failure';
				END;
				$$ LANGUAGE plpgsql
				""");
		jdbcTemplate.execute("""
				CREATE TRIGGER billing_test_fail_tax_line
				BEFORE INSERT ON transaction_tax_lines
				FOR EACH ROW EXECUTE FUNCTION billing_test_fail_tax_line()
				""");
		try {
			send("POST", "/transactions", request("transactions/flight"), 500);
			assertNoTransactionRows();
		}
		finally {
			jdbcTemplate.execute("DROP TRIGGER IF EXISTS billing_test_fail_tax_line ON transaction_tax_lines");
			jdbcTemplate.execute("DROP FUNCTION IF EXISTS billing_test_fail_tax_line()");
		}

		JsonNode created = post(request("transactions/flight"));
		assertResponse(created, "transactions/flight");
		assertThat(count("transactions")).isEqualTo(1);
	}

	@Test
	void overlappingPartialPatchesKeepBothFields() throws Exception {
		JsonNode created = post(request("transactions/flight"));
		String id = created.get("id").asString();
		CountDownLatch start = new CountDownLatch(1);
		String total = objectMapper.writeValueAsString(objectMapper.createObjectNode().put("total", new BigDecimal("111.00")));
		String currency = objectMapper.writeValueAsString(objectMapper.createObjectNode().put("currency", "USD"));
		try (var executor = Executors.newFixedThreadPool(2)) {
			Future<HttpResponse<String>> first = executor.submit(() -> sendRaw("PATCH", "/transactions/" + id, total, start));
			Future<HttpResponse<String>> second = executor.submit(() -> sendRaw("PATCH", "/transactions/" + id, currency, start));
			start.countDown();
			assertThat(List.of(first.get(), second.get())).extracting(HttpResponse::statusCode).containsExactly(200, 200);
		}

		JsonNode loaded = getTransaction(id);
		assertThat(loaded.get("currency").asString()).isEqualTo("USD");
		assertThat(loaded.get("total").decimalValue()).isEqualTo(new BigDecimal("111.00"));
		assertSameDocument(created.get("metadata"), loaded.get("metadata"));
		assertSameDocument(created.get("tax_lines"), loaded.get("tax_lines"));
		assertSameDocument(created.get("fee_lines"), loaded.get("fee_lines"));
		assertThat(jdbcTemplate.queryForObject("select btrim(currency) from transactions", String.class)).isEqualTo("USD");
		assertThat(jdbcTemplate.queryForObject("select total from transactions", BigDecimal.class)).isEqualByComparingTo("111.00");
		assertThat(count("transaction_tax_lines")).isEqualTo(1);
		assertThat(count("transaction_fee_lines")).isEqualTo(1);
	}

	@Test
	void listsEqualOccurredAtByIdDescending() {
		ObjectNode earlierId = (ObjectNode) request("transactions/flight").deepCopy();
		ObjectNode laterId = (ObjectNode) request("transactions/hotel").deepCopy();
		earlierId.put("occurred_at", "2026-04-01T00:00:00Z");
		laterId.put("occurred_at", "2026-04-01T00:00:00Z");
		post(earlierId);
		post(laterId);

		List<String> expected = jdbcTemplate.query(
				"select id::text from transactions order by occurred_at desc, id desc",
				(rs, rowNum) -> rs.getString(1));
		JsonNode page = client.get()
				.uri("/transactions")
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(page.get("total").asInt()).isEqualTo(2);
		assertThat(page.get("items")).extracting(item -> item.get("id").asString()).containsExactlyElementsOf(expected);
		for (JsonNode item : page.get("items")) {
			assertSameDocument(getTransaction(item.get("id").asString()), item);
		}

		JsonNode second = client.get()
				.uri(builder -> builder.path("/transactions").queryParam("limit", 1).queryParam("offset", 1).build())
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(second.get("total").asInt()).isEqualTo(2);
		assertThat(second.get("items")).hasSize(1);
		assertThat(second.get("items").get(0).get("id").asString()).isEqualTo(expected.get(1));
	}

	private void assertInvalidPage(String name, int value) {
		JsonNode error = client.get()
				.uri(builder -> builder.path("/transactions").queryParam(name, value).build())
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertResponse(error, "errors/invalid-request");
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
		client.post()
				.uri("/invoices")
				.contentType(MediaType.APPLICATION_JSON)
				.body(bind(request("invoices/replace-with-hotel"), java.util.Map.of("hotel_id", transactionId)))
				.exchange()
				.expectStatus().isCreated();
	}

	private void assertStoredFlightIsTheOriginal() {
		assertThat(jdbcTemplate.queryForObject("select total from transactions", BigDecimal.class)).isEqualByComparingTo("220.00");
		assertThat(storedCoupon()).isEqualTo("EI152");
		assertThat(count("transaction_tax_lines")).isEqualTo(1);
		assertThat(count("transaction_fee_lines")).isEqualTo(1);
	}

	private String storedCoupon() {
		return jdbcTemplate.queryForObject(
				"select metadata #>> '{coupons,0,flight_number}' from transactions",
				String.class);
	}

	private ObjectNode flightWith(String field, JsonNode value) {
		ObjectNode body = (ObjectNode) request("transactions/flight").deepCopy();
		body.set(field, value);
		return body;
	}

	private void assertRejected(JsonNode body) {
		truncateTables();
		assertResponse(send("POST", "/transactions", body, 400), "errors/invalid-request");
		assertNoTransactionRows();
	}

	private JsonNode getStatus(String path, int status) {
		return client.get()
				.uri(path)
				.exchange()
				.expectStatus().isEqualTo(status)
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
	}

	private JsonNode send(String method, String path, JsonNode body, int status) {
		var spec = switch (method) {
			case "DELETE" -> client.delete().uri(path);
			case "PATCH" -> client.patch().uri(path).contentType(MediaType.APPLICATION_JSON).body(body);
			case "POST" -> client.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body);
			default -> throw new IllegalArgumentException(method);
		};
		var result = spec.exchange().expectStatus().isEqualTo(status);
		if (status == 204) {
			result.expectBody().isEmpty();
			return null;
		}
		return result.expectBody(JsonNode.class).returnResult().getResponseBody();
	}

	private JsonNode postInvoice(String transactionId) {
		return client.post()
				.uri("/invoices")
				.contentType(MediaType.APPLICATION_JSON)
				.body(bind(request("invoices/replace-with-hotel"), java.util.Map.of("hotel_id", transactionId)))
				.exchange()
				.expectStatus().isCreated()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
	}

	private HttpResponse<String> sendRaw(String method, String path, String json, CountDownLatch start) throws Exception {
		start.await();
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
				.header("Content-Type", "application/json")
				.method(method, HttpRequest.BodyPublishers.ofString(json))
				.build();
		return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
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
