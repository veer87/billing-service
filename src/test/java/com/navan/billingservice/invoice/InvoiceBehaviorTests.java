package com.navan.billingservice.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;

import com.navan.billingservice.transaction.TransactionApiTest;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class InvoiceBehaviorTests extends TransactionApiTest {

	@LocalServerPort
	int port;

	@Test
	void createsAnInvoiceFromAllFiveTransactions() {
		Map<String, JsonNode> transactions = seedTransactions();
		JsonNode created = postInvoice(allTypesRequest(transactions));

		assertThat(created.get("created_at").asString()).isEqualTo(created.get("updated_at").asString());
		assertResponse(created, "invoices/all-types");
		assertResponse(getInvoice(created.get("id").asString()), "invoices/all-types");
		assertThat(count("invoice_transaction_snapshots")).isEqualTo(5);
		assertThat(count("invoice_tax_lines")).isEqualTo(2);
		assertThat(count("invoice_fee_lines")).isEqualTo(2);
	}

	@Test
	void invoiceSnapshotStaysUnchangedWhenTheFlightTotalChanges() {
		Map<String, JsonNode> transactions = seedTransactions();
		JsonNode created = postInvoice(allTypesRequest(transactions));
		String flightId = transactions.get("flight").get("id").asString();

		jdbcTemplate.update(
				"update transactions set total = ? where id = ?",
				new BigDecimal("999.0000"),
				UUID.fromString(flightId));

		assertResponse(getInvoice(created.get("id").asString()), "invoices/all-types");
		assertThat(getTransaction(flightId).get("total").decimalValue()).isEqualByComparingTo("999.00");
	}

	@Test
	void mixedCurrencyInvoiceReturnsConflictAndWritesNothing() {
		JsonNode flight = post(request("transactions/flight"));
		JsonNode rail = post(request("transactions/rail-usd"));
		JsonNode body = bind(request("invoices/mixed-currency"), Map.of(
				"flight_id", flight.get("id").asString(),
				"rail_id", rail.get("id").asString()));

		JsonNode error = client.post()
				.uri("/invoices")
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.exchange()
				.expectStatus().isEqualTo(409)
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertResponse(error, "errors/mixed-currency");
		assertThat(count("invoices")).isZero();
		assertThat(count("invoice_transaction_snapshots")).isZero();
	}

	@Test
	void deletingAnInvoiceKeepsItsTransactions() {
		JsonNode flight = post(request("transactions/flight"));
		post(request("transactions/hotel"));
		JsonNode invoice = postInvoice(bind(
				request("invoices/replace-with-hotel"),
				Map.of("hotel_id", flight.get("id").asString())));

		client.delete()
				.uri("/invoices/{id}", invoice.get("id").asString())
				.exchange()
				.expectStatus().isNoContent();

		JsonNode missing = client.get()
				.uri("/invoices/{id}", invoice.get("id").asString())
				.exchange()
				.expectStatus().isNotFound()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertResponse(missing, "errors/not-found");
		assertThat(count("invoices")).isZero();
		assertThat(count("invoice_transaction_snapshots")).isZero();
		assertThat(count("transactions")).isEqualTo(2);
		assertResponse(getTransaction(flight.get("id").asString()), "transactions/flight");

		JsonNode patch = request("transactions/patch-total");
		JsonNode updated = client.patch()
				.uri("/transactions/{id}", flight.get("id").asString())
				.contentType(MediaType.APPLICATION_JSON)
				.body(patch)
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(updated.get("total").decimalValue()).isEqualByComparingTo(patch.get("total").decimalValue());
	}

	@Test
	void listsInvoicesWithATotalIndependentOfThePage() {
		JsonNode flight = postInvoice(bind(
				request("invoices/replace-with-hotel"),
				Map.of("hotel_id", post(request("transactions/flight")).get("id").asString())));
		JsonNode hotel = postInvoice(bind(
				request("invoices/replace-with-hotel"),
				Map.of("hotel_id", post(request("transactions/hotel")).get("id").asString())));
		stamp(flight.get("id").asString(), Instant.parse("2026-01-01T00:00:00Z"));
		stamp(hotel.get("id").asString(), Instant.parse("2026-02-01T00:00:00Z"));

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
		assertThat(page.get("items").get(0).get("id").asString()).isEqualTo(hotel.get("id").asString());
		assertSameDocument(getInvoice(hotel.get("id").asString()), page.get("items").get(0));

		JsonNode firstPage = client.get()
				.uri(builder -> builder.path("/invoices").queryParam("limit", 1).queryParam("offset", 0).build())
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(firstPage.get("total").asInt()).isEqualTo(2);
		assertThat(firstPage.get("items")).hasSize(1);
		assertThat(firstPage.get("items").get(0).get("id").asString()).isEqualTo(hotel.get("id").asString());

		assertInvalidPage("limit", 0);
		assertInvalidPage("limit", 1000);
		assertInvalidPage("offset", -1);
	}

	@Test
	void createsAnInvoiceFromOneTransactionId() {
		JsonNode flight = post(request("transactions/flight"));
		JsonNode created = postInvoice(objectMapper.createObjectNode().put("transaction_id", flight.get("id").asString()));
		assertThat(created.get("transactions")).hasSize(1);
		assertThat(created.get("transactions").get(0).get("transaction_id").asString()).isEqualTo(flight.get("id").asString());
		assertThat(count("invoices")).isEqualTo(1);
		assertThat(count("invoice_transaction_snapshots")).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("select total from invoices", BigDecimal.class)).isEqualByComparingTo("220.00");
	}

	@Test
	void rejectsInvalidInvoiceMembersWithoutWriting() {
		JsonNode flight = post(request("transactions/flight"));
		String id = flight.get("id").asString();

		assertResponse(postInvoiceStatus(objectMapper.createObjectNode().put("transaction_id", UUID.randomUUID().toString()), 404), "errors/not-found");
		assertThat(count("invoices")).isZero();

		ArrayNode repeated = objectMapper.createArrayNode().add(id).add(id);
		JsonNode duplicate = postInvoiceStatus(objectMapper.createObjectNode().set("transaction_ids", repeated), 409);
		assertThat(duplicate.get("error").asString()).isEqualTo("duplicate_transaction_id");
		assertThat(count("invoices")).isZero();

		ObjectNode both = objectMapper.createObjectNode();
		both.put("transaction_id", id);
		both.set("transaction_ids", objectMapper.createArrayNode().add(id));
		assertResponse(postInvoiceStatus(both, 400), "errors/invalid-request");
		assertResponse(postInvoiceStatus(objectMapper.createObjectNode(), 400), "errors/invalid-request");
		assertResponse(postInvoiceStatus(objectMapper.createObjectNode().set("transaction_ids", objectMapper.createArrayNode()), 400), "errors/invalid-request");
		assertThat(count("invoices")).isZero();
		assertThat(count("invoice_transaction_snapshots")).isZero();
	}

	@Test
	void repeatedIdsOnPatchLeaveTheInvoiceUnchanged() {
		JsonNode flight = post(request("transactions/flight"));
		JsonNode created = postInvoice(objectMapper.createObjectNode().put("transaction_id", flight.get("id").asString()));
		String invoiceId = created.get("id").asString();
		ArrayNode repeated = objectMapper.createArrayNode().add(flight.get("id").asString()).add(flight.get("id").asString());
		JsonNode conflict = send("PATCH", "/invoices/" + invoiceId, objectMapper.createObjectNode().set("transaction_ids", repeated), 409);
		assertThat(conflict.get("error").asString()).isEqualTo("duplicate_transaction_id");
		assertSameDocument(getInvoice(invoiceId), created);
		assertThat(count("invoice_transaction_snapshots")).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("select total from invoices", BigDecimal.class)).isEqualByComparingTo("220.00");
	}

	@Test
	void snapshotInsertFailureLeavesThePreviousInvoice() {
		Map<String, JsonNode> transactions = seedTransactions();
		JsonNode created = postInvoice(allTypesRequest(transactions));
		String invoiceId = created.get("id").asString();
		jdbcTemplate.execute("""
				CREATE OR REPLACE FUNCTION billing_test_fail_snapshot() RETURNS trigger AS $$
				BEGIN
				    RAISE EXCEPTION 'forced snapshot failure';
				END;
				$$ LANGUAGE plpgsql
				""");
		jdbcTemplate.execute("""
				CREATE TRIGGER billing_test_fail_snapshot
				BEFORE INSERT ON invoice_transaction_snapshots
				FOR EACH ROW EXECUTE FUNCTION billing_test_fail_snapshot()
				""");
		try {
			send("PATCH", "/invoices/" + invoiceId, bind(
					request("invoices/replace-with-hotel"),
					Map.of("hotel_id", transactions.get("hotel").get("id").asString())), 500);
			assertResponse(getInvoice(invoiceId), "invoices/all-types");
			assertThat(count("invoice_transaction_snapshots")).isEqualTo(5);
			assertThat(count("invoice_tax_lines")).isEqualTo(2);
			assertThat(count("invoice_fee_lines")).isEqualTo(2);
			assertThat(jdbcTemplate.queryForObject("select btrim(currency) from invoices", String.class)).isEqualTo("EUR");
			assertThat(jdbcTemplate.queryForObject("select total from invoices", BigDecimal.class)).isEqualByComparingTo("685.70");
		}
		finally {
			jdbcTemplate.execute("DROP TRIGGER IF EXISTS billing_test_fail_snapshot ON invoice_transaction_snapshots");
			jdbcTemplate.execute("DROP FUNCTION IF EXISTS billing_test_fail_snapshot()");
		}
	}

	@Test
	void invoiceCreateBlocksAConcurrentTransactionPatch() throws Exception {
		JsonNode flight = post(request("transactions/flight"));
		String id = flight.get("id").asString();
		DataSource dataSource = jdbcTemplate.getDataSource();
		assertThat(dataSource).isNotNull();
		try (Connection lock = dataSource.getConnection()) {
			lock.setAutoCommit(true);
			lock.createStatement().execute("SELECT pg_advisory_lock(4242)");
			jdbcTemplate.execute("""
					CREATE OR REPLACE FUNCTION billing_test_wait_snapshot() RETURNS trigger AS $$
					BEGIN
					    PERFORM pg_advisory_lock(4242);
					    PERFORM pg_advisory_unlock(4242);
					    RETURN NEW;
					END;
					$$ LANGUAGE plpgsql
					""");
			jdbcTemplate.execute("""
					CREATE TRIGGER billing_test_wait_snapshot
					BEFORE INSERT ON invoice_transaction_snapshots
					FOR EACH ROW EXECUTE FUNCTION billing_test_wait_snapshot()
					""");
			ExecutorService executor = Executors.newFixedThreadPool(2);
			try {
				String invoiceBody = objectMapper.writeValueAsString(
						objectMapper.createObjectNode().put("transaction_id", id));
				String patchBody = objectMapper.writeValueAsString(request("transactions/patch-total"));
				Future<HttpResponse<String>> invoice = executor.submit(() -> sendRaw("POST", "/invoices", invoiceBody));
				waitForUngrantedAdvisoryLock();
				Future<HttpResponse<String>> patch = executor.submit(() -> sendRaw("PATCH", "/transactions/" + id, patchBody));
				lock.createStatement().execute("SELECT pg_advisory_unlock(4242)");
				HttpResponse<String> invoiceResponse = invoice.get(20, TimeUnit.SECONDS);
				HttpResponse<String> patchResponse = patch.get(20, TimeUnit.SECONDS);
				assertThat(invoiceResponse.statusCode()).isEqualTo(201);
				assertThat(patchResponse.statusCode()).isEqualTo(409);
				assertThat(objectMapper.readTree(patchResponse.body()).get("error").asString()).isEqualTo("billed_transaction");
				assertResponse(getTransaction(id), "transactions/flight");
				assertThat(jdbcTemplate.queryForObject("select total from transactions", BigDecimal.class)).isEqualByComparingTo("220.00");
				assertThat(count("invoices")).isEqualTo(1);
				assertThat(count("invoice_transaction_snapshots")).isEqualTo(1);
			}
			finally {
				lock.createStatement().execute("SELECT pg_advisory_unlock(4242)");
				executor.shutdown();
				executor.awaitTermination(20, TimeUnit.SECONDS);
				jdbcTemplate.execute("DROP TRIGGER IF EXISTS billing_test_wait_snapshot ON invoice_transaction_snapshots");
				jdbcTemplate.execute("DROP FUNCTION IF EXISTS billing_test_wait_snapshot()");
			}
		}
	}

	@Test
	void overlappingInvoiceUpdatesLeaveOneCompleteSnapshotSet() throws Exception {
		JsonNode flight = post(request("transactions/flight"));
		JsonNode hotel = post(request("transactions/hotel"));
		JsonNode created = postInvoice(objectMapper.createObjectNode().put("transaction_id", flight.get("id").asString()));
		String invoiceId = created.get("id").asString();
		String flightBody = objectMapper.writeValueAsString(
				objectMapper.createObjectNode().put("transaction_id", flight.get("id").asString()));
		String hotelBody = objectMapper.writeValueAsString(
				objectMapper.createObjectNode().put("transaction_id", hotel.get("id").asString()));
		CountDownLatch start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			Future<HttpResponse<String>> first = executor.submit(() -> sendRaw("PATCH", "/invoices/" + invoiceId, flightBody, start));
			Future<HttpResponse<String>> second = executor.submit(() -> sendRaw("PATCH", "/invoices/" + invoiceId, hotelBody, start));
			start.countDown();
			assertThat(List.of(first.get(), second.get())).extracting(HttpResponse::statusCode).containsExactly(200, 200);
		}

		assertThat(count("invoice_transaction_snapshots")).isEqualTo(1);
		String storedTransaction = jdbcTemplate.queryForObject(
				"select transaction_id::text from invoice_transaction_snapshots",
				String.class);
		assertThat(storedTransaction).isIn(flight.get("id").asString(), hotel.get("id").asString());
		BigDecimal expectedTotal = flight.get("id").asString().equals(storedTransaction)
				? new BigDecimal("220.00")
				: new BigDecimal("331.70");
		assertThat(jdbcTemplate.queryForObject("select total from invoices", BigDecimal.class)).isEqualByComparingTo(expectedTotal);
		JsonNode loaded = getInvoice(invoiceId);
		assertThat(loaded.get("transactions")).hasSize(1);
		assertThat(loaded.get("transactions").get(0).get("transaction_id").asString()).isEqualTo(storedTransaction);
		assertThat(loaded.get("total").decimalValue()).isEqualByComparingTo(expectedTotal);
	}

	@Test
	void listsEqualCreatedAtByIdDescending() {
		JsonNode first = postInvoice(objectMapper.createObjectNode().put(
				"transaction_id", post(request("transactions/flight")).get("id").asString()));
		JsonNode second = postInvoice(objectMapper.createObjectNode().put(
				"transaction_id", post(request("transactions/hotel")).get("id").asString()));
		Instant createdAt = Instant.parse("2026-04-01T00:00:00Z");
		stamp(first.get("id").asString(), createdAt);
		stamp(second.get("id").asString(), createdAt);

		List<String> expected = jdbcTemplate.query(
				"select id::text from invoices order by created_at desc, id desc",
				(rs, rowNum) -> rs.getString(1));
		JsonNode page = client.get()
				.uri("/invoices")
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(page.get("total").asInt()).isEqualTo(2);
		assertThat(page.get("items")).extracting(item -> item.get("id").asString()).containsExactlyElementsOf(expected);
		for (JsonNode item : page.get("items")) {
			assertSameDocument(getInvoice(item.get("id").asString()), item);
		}

		JsonNode secondPage = client.get()
				.uri(builder -> builder.path("/invoices").queryParam("limit", 1).queryParam("offset", 1).build())
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(secondPage.get("total").asInt()).isEqualTo(2);
		assertThat(secondPage.get("items").get(0).get("id").asString()).isEqualTo(expected.get(1));
	}

	@Test
	void patchingAnInvoiceRebuildsTheSnapshotAndAFailedPatchLeavesIt() {
		Map<String, JsonNode> transactions = seedTransactions();
		JsonNode created = postInvoice(allTypesRequest(transactions));
		String invoiceId = created.get("id").asString();

		JsonNode missing = client.patch()
				.uri("/invoices/{id}", invoiceId)
				.contentType(MediaType.APPLICATION_JSON)
				.body(bind(request("invoices/replace-with-hotel"), Map.of("hotel_id", UUID.randomUUID().toString())))
				.exchange()
				.expectStatus().isNotFound()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertResponse(missing, "errors/not-found");
		assertResponse(getInvoice(invoiceId), "invoices/all-types");

		JsonNode usd = post(request("transactions/rail-usd"));
		JsonNode mixed = client.patch()
				.uri("/invoices/{id}", invoiceId)
				.contentType(MediaType.APPLICATION_JSON)
				.body(bind(request("invoices/mixed-currency"), Map.of(
						"flight_id", transactions.get("flight").get("id").asString(),
						"rail_id", usd.get("id").asString())))
				.exchange()
				.expectStatus().isEqualTo(409)
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertResponse(mixed, "errors/mixed-currency");
		assertResponse(getInvoice(invoiceId), "invoices/all-types");

		JsonNode replaced = client.patch()
				.uri("/invoices/{id}", invoiceId)
				.contentType(MediaType.APPLICATION_JSON)
				.body(bind(request("invoices/replace-with-hotel"), Map.of(
						"hotel_id", transactions.get("hotel").get("id").asString())))
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertThat(replaced.get("id").asString()).isEqualTo(invoiceId);
		assertThat(replaced.get("created_at").asString()).isEqualTo(created.get("created_at").asString());
		assertThat(replaced.get("transactions").get(0).get("transaction_id").asString())
				.isEqualTo(transactions.get("hotel").get("id").asString());
		assertResponse(replaced, "invoices/replace-with-hotel");
		assertThat(count("invoice_transaction_snapshots")).isEqualTo(1);
		assertThat(count("invoice_tax_lines")).isEqualTo(1);
		assertThat(count("invoice_fee_lines")).isZero();
	}

	private Map<String, JsonNode> seedTransactions() {
		Map<String, JsonNode> transactions = new LinkedHashMap<>();
		for (String name : List.of("flight", "hotel", "rail", "trip-fee", "agent-call-fee")) {
			transactions.put(name, post(request("transactions/" + name)));
		}
		return transactions;
	}

	private JsonNode allTypesRequest(Map<String, JsonNode> transactions) {
		return bind(request("invoices/all-types"), Map.of(
				"flight_id", transactions.get("flight").get("id").asString(),
				"hotel_id", transactions.get("hotel").get("id").asString(),
				"rail_id", transactions.get("rail").get("id").asString(),
				"trip_fee_id", transactions.get("trip-fee").get("id").asString(),
				"agent_call_fee_id", transactions.get("agent-call-fee").get("id").asString()));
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

	private JsonNode getInvoice(String id) {
		return client.get()
				.uri("/invoices/{id}", id)
				.exchange()
				.expectStatus().isOk()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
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

	private void assertInvalidPage(String name, int value) {
		JsonNode error = client.get()
				.uri(builder -> builder.path("/invoices").queryParam(name, value).build())
				.exchange()
				.expectStatus().isBadRequest()
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
		assertResponse(error, "errors/invalid-request");
	}

	private void stamp(String invoiceId, Instant createdAt) {
		jdbcTemplate.update(
				"update invoices set created_at = ?, updated_at = ? where id = ?",
				Timestamp.from(createdAt),
				Timestamp.from(createdAt),
				UUID.fromString(invoiceId));
	}

	private JsonNode postInvoiceStatus(JsonNode body, int status) {
		return send("POST", "/invoices", body, status);
	}

	private JsonNode send(String method, String path, JsonNode body, int status) {
		var spec = "PATCH".equals(method)
				? client.patch().uri(path).contentType(MediaType.APPLICATION_JSON).body(body)
				: client.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body);
		return spec.exchange()
				.expectStatus().isEqualTo(status)
				.expectBody(JsonNode.class)
				.returnResult()
				.getResponseBody();
	}

	private HttpResponse<String> sendRaw(String method, String path, String json) throws Exception {
		return sendRaw(method, path, json, new CountDownLatch(0));
	}

	private HttpResponse<String> sendRaw(String method, String path, String json, CountDownLatch start) throws Exception {
		start.await();
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
				.header("Content-Type", "application/json")
				.method(method, HttpRequest.BodyPublishers.ofString(json))
				.build();
		return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
	}

	private void waitForUngrantedAdvisoryLock() throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (System.nanoTime() < deadline) {
			Integer waiting = jdbcTemplate.queryForObject(
					"select count(*) from pg_locks where locktype = 'advisory' and not granted",
					Integer.class);
			if (waiting != null && waiting > 0) {
				return;
			}
			Thread.sleep(50);
		}
		throw new AssertionError("invoice create did not wait on the advisory lock");
	}

}
