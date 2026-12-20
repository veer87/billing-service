package com.navan.billingservice.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatusCode;
import org.yaml.snakeyaml.Yaml;

class OpenApiDocumentationTest extends TransactionApiTest {

	@Test
	void contractListsTheBillingApi() {
		String document = client.get()
				.uri("/billing-service.yaml")
				.exchange()
				.expectStatus().isOk()
				.expectBody(String.class)
				.returnResult()
				.getResponseBody();
		Map<String, Object> spec = new Yaml().load(document);

		assertThat(spec.get("openapi").toString()).startsWith("3.");
		Map<String, Object> paths = map(spec.get("paths"));
		assertThat(operation(paths, "/transactions")).containsKeys("post", "get");
		assertThat(operation(paths, "/transactions/{id}")).containsKeys("get", "patch", "delete");
		assertThat(operation(paths, "/invoices")).containsKeys("post", "get");
		assertThat(operation(paths, "/invoices/{id}")).containsKeys("get", "patch", "delete");

		Map<String, Object> parameters = map(map(spec.get("components")).get("parameters"));
		assertThat(map(parameters.get("Limit")).get("name")).isEqualTo("limit");
		assertThat(map(parameters.get("Offset")).get("name")).isEqualTo("offset");
		assertThat(operation(paths, "/transactions").get("get").toString()).contains("Limit", "Offset");
		assertThat(operation(paths, "/invoices").get("get").toString()).contains("Limit", "Offset");

		Map<String, Object> schemas = map(map(spec.get("components")).get("schemas"));
		assertThat(map(schemas.get("CreateTransactionRequest")).get("properties")).isInstanceOf(Map.class);
		assertThat(map(map(schemas.get("CreateTransactionRequest")).get("properties"))).containsKeys("external_id", "currency", "metadata");
		assertThat(map(schemas.get("CreateTransactionRequest")).get("required").toString()).contains("external_id");
		assertThat(map(map(schemas.get("TransactionPatch")).get("properties"))).containsKey("occurred_at");
		assertThat(map(map(schemas.get("ApiError")).get("properties"))).containsKey("existing_id");
		assertThat(map(map(schemas.get("RailLeg")).get("properties"))).containsKey("class");

		assertThat(document).contains("duplicate_external_id");
		assertThat(document).contains("mixed_currency");
		assertThat(document).contains("not_found");
		assertThat(document).contains("billed_transaction");
		assertThat(document).contains("duplicate_transaction_id");
		assertThat(document).contains("invalid_request");

		HttpStatusCode ui = client.get()
				.uri("/swagger-ui/index.html")
				.exchange()
				.returnResult(String.class)
				.getStatus();
		assertThat(ui.is2xxSuccessful() || ui.is3xxRedirection()).isTrue();
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> map(Object value) {
		return (Map<String, Object>) value;
	}

	private static Map<String, Object> operation(Map<String, Object> paths, String path) {
		return map(paths.get(path));
	}

}
