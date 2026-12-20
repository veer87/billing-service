package com.navan.billingservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.navan.billingservice.dto.MetadataDocuments;
import com.navan.billingservice.dto.UpdateTransactionRequest;
import com.navan.billingservice.dto.metadata.FlightMetadata;
import com.navan.billingservice.exception.InvalidTransactionException;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

class TransactionPatchParserTest {

	private final ObjectMapper mapper = JsonMapper.builder()
			.findAndAddModules()
			.propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
			.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
			.build();

	private final TransactionPatchParser parser = new TransactionPatchParser(new MetadataDocuments(mapper));

	@Test
	void rejectsAMissingOrNonObjectBody() {
		assertThatThrownBy(() -> parser.parse(null, "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("body must be an object");
		assertThatThrownBy(() -> parser.parse(json("[]"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("body must be an object");
	}

	@Test
	void rejectsTypeAndExternalId() {
		assertThatThrownBy(() -> parser.parse(json("{ \"type\": \"flight\" }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("type and external_id cannot change");
		assertThatThrownBy(() -> parser.parse(json("{ \"external_id\": \"flt-1\" }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("type and external_id cannot change");
	}

	@Test
	void parsesPresentScalarFieldsAndLeavesTheRestAbsent() {
		UpdateTransactionRequest request = parser.parse(json("""
				{ "currency": "gbp", "occurred_at": "2026-04-01T00:00:00Z", "total": 12.5 }
				"""), "flight");

		assertThat(request.currency()).isEqualTo("GBP");
		assertThat(request.occurredAt()).isEqualTo(Instant.parse("2026-04-01T00:00:00Z"));
		assertThat(request.total()).isEqualTo(new BigDecimal("12.50"));
		assertThat(request.currencyPresent()).isTrue();
		assertThat(request.occurredAtPresent()).isTrue();
		assertThat(request.totalPresent()).isTrue();
		assertThat(request.taxLinesPresent()).isFalse();
		assertThat(request.feeLinesPresent()).isFalse();
		assertThat(request.metadataPresent()).isFalse();
		assertThat(request.taxLines()).isNull();
	}

	@Test
	void rejectsMalformedScalars() {
		assertThatThrownBy(() -> parser.parse(json("{ \"currency\": 1 }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("currency is required");
		assertThatThrownBy(() -> parser.parse(json("{ \"currency\": null }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("currency is required");
		assertThatThrownBy(() -> parser.parse(json("{ \"currency\": \"US\" }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("currency is required");
		assertThatThrownBy(() -> parser.parse(json("{ \"occurred_at\": 1 }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("occurred_at is required");
		assertThatThrownBy(() -> parser.parse(json("{ \"occurred_at\": \"tomorrow\" }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("occurred_at must be an instant");
		assertThatThrownBy(() -> parser.parse(json("{ \"total\": \"12\" }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("total is required");
		assertThatThrownBy(() -> parser.parse(json("{ \"total\": null }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("total is required");
		assertThatThrownBy(() -> parser.parse(json("{ \"total\": 12.345 }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("amount must have at most 2 decimal places");
	}

	@Test
	void parsesTaxAndFeeLines() {
		UpdateTransactionRequest request = parser.parse(json("""
				{
				  "tax_lines": [
				    { "name": "VAT", "amount": 1.5 },
				    { "name": "City", "rate": 0.125, "amount": 2 }
				  ],
				  "fee_lines": [{ "name": "YQ", "amount": 3 }]
				}
				"""), "flight");

		assertThat(request.taxLines()).hasSize(2);
		assertThat(request.taxLines().get(0).rate()).isNull();
		assertThat(request.taxLines().get(0).amount()).isEqualTo(new BigDecimal("1.50"));
		assertThat(request.taxLines().get(1).rate()).isEqualByComparingTo("0.125");
		assertThat(request.feeLines()).singleElement().satisfies(line -> {
			assertThat(line.name()).isEqualTo("YQ");
			assertThat(line.amount()).isEqualTo(new BigDecimal("3.00"));
		});
	}

	@Test
	void rejectsMalformedTaxAndFeeLines() {
		assertThatThrownBy(() -> parser.parse(json("{ \"tax_lines\": {} }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("tax_lines must be an array");
		assertThatThrownBy(() -> parser.parse(json("{ \"tax_lines\": [1] }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("tax line must be an object");
		assertThatThrownBy(() -> parser.parse(json("{ \"tax_lines\": [{ \"amount\": 1 }] }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("name is required");
		assertThatThrownBy(() -> parser.parse(json("{ \"tax_lines\": [{ \"name\": \" \", \"amount\": 1 }] }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("name is required");
		assertThatThrownBy(() -> parser.parse(json("{ \"tax_lines\": [{ \"name\": \"%s\", \"amount\": 1 }] }".formatted("A".repeat(256))), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("name is required");
		assertThatThrownBy(() -> parser.parse(json("{ \"tax_lines\": [{ \"name\": \"VAT\", \"rate\": null, \"amount\": null }] }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("amount is required");
		assertThatThrownBy(() -> parser.parse(json("{ \"tax_lines\": [{ \"name\": \"VAT\", \"rate\": 1.1234567, \"amount\": 1 }] }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("rate must have at most 6 decimal places");
		assertThatThrownBy(() -> parser.parse(json("{ \"fee_lines\": {} }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("fee_lines must be an array");
		assertThatThrownBy(() -> parser.parse(json("{ \"fee_lines\": [null] }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("fee line must be an object");
		assertThatThrownBy(() -> parser.parse(json("{ \"fee_lines\": [{ \"name\": \"YQ\" }] }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("amount is required");
	}

	@Test
	void parsesAndRejectsMetadata() {
		UpdateTransactionRequest request = parser.parse(json("""
				{
				  "metadata": {
				    "origin": "DUB",
				    "destination": "LHR",
				    "fare": 180.00,
				    "coupons": [{
				      "flight_number": "EI152",
				      "from": "DUB",
				      "to": "LHR",
				      "departure": "2026-03-15T07:40:00Z",
				      "arrival": "2026-03-15T09:05:00Z"
				    }]
				  }
				}
				"""), "flight");
		assertThat(request.metadataPresent()).isTrue();
		assertThat(request.metadata()).isInstanceOf(FlightMetadata.class);

		assertThatThrownBy(() -> parser.parse(json("{ \"metadata\": { \"seat\": \"1A\" } }"), "flight"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("seat is unknown");
	}

	private JsonNode json(String body) {
		return mapper.readTree(body);
	}

}
