package com.navan.billingservice.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.navan.billingservice.dto.FeeLineRequest;
import com.navan.billingservice.dto.MetadataDocuments;
import com.navan.billingservice.dto.TaxLineRequest;
import com.navan.billingservice.dto.UpdateTransactionRequest;
import com.navan.billingservice.exception.InvalidTransactionException;

import tools.jackson.databind.JsonNode;

@Component
public class TransactionPatchParser {

	private final MetadataDocuments metadataDocuments;

	public TransactionPatchParser(MetadataDocuments metadataDocuments) {
		this.metadataDocuments = metadataDocuments;
	}

	public UpdateTransactionRequest parse(JsonNode body, String type) {
		if (body == null || !body.isObject()) {
			throw new InvalidTransactionException("body must be an object");
		}
		if (present(body, "type") || present(body, "external_id")) {
			throw new InvalidTransactionException("type and external_id cannot change");
		}
		boolean currencyPresent = present(body, "currency");
		boolean occurredAtPresent = present(body, "occurred_at");
		boolean totalPresent = present(body, "total");
		boolean taxLinesPresent = present(body, "tax_lines");
		boolean feeLinesPresent = present(body, "fee_lines");
		boolean metadataPresent = present(body, "metadata");
		return new UpdateTransactionRequest(
				currencyPresent ? currency(body.get("currency")) : null,
				occurredAtPresent ? instant(body.get("occurred_at")) : null,
				totalPresent ? money(body.get("total"), "total") : null,
				taxLinesPresent ? taxLines(body.get("tax_lines")) : null,
				feeLinesPresent ? feeLines(body.get("fee_lines")) : null,
				metadataPresent ? metadataDocuments.read(type, body.get("metadata")) : null,
				currencyPresent,
				occurredAtPresent,
				totalPresent,
				taxLinesPresent,
				feeLinesPresent,
				metadataPresent);
	}

	private boolean present(JsonNode body, String name) {
		return body.get(name) != null;
	}

	private String currency(JsonNode node) {
		if (!node.isString()) {
			throw new InvalidTransactionException("currency is required");
		}
		return CurrencyCodes.require(node.asString());
	}

	private Instant instant(JsonNode node) {
		if (!node.isString()) {
			throw new InvalidTransactionException("occurred_at is required");
		}
		try {
			return Instant.parse(node.asString());
		}
		catch (DateTimeParseException ex) {
			throw new InvalidTransactionException("occurred_at must be an instant");
		}
	}

	private BigDecimal decimal(JsonNode node, String name) {
		if (node == null || node.isNull() || !node.isNumber()) {
			throw new InvalidTransactionException(name + " is required");
		}
		return node.decimalValue();
	}

	private BigDecimal money(JsonNode node, String name) {
		return MoneyRules.money(decimal(node, name));
	}

	private List<TaxLineRequest> taxLines(JsonNode node) {
		if (!node.isArray()) {
			throw new InvalidTransactionException("tax_lines must be an array");
		}
		List<TaxLineRequest> lines = new ArrayList<>();
		for (JsonNode line : node) {
			if (line == null || !line.isObject()) {
				throw new InvalidTransactionException("tax line must be an object");
			}
			BigDecimal rate = line.get("rate") == null || line.get("rate").isNull()
					? null
					: MoneyRules.rate(decimal(line.get("rate"), "rate"));
			lines.add(new TaxLineRequest(requiredText(line, "name"), rate, money(line.get("amount"), "amount")));
		}
		return List.copyOf(lines);
	}

	private List<FeeLineRequest> feeLines(JsonNode node) {
		if (!node.isArray()) {
			throw new InvalidTransactionException("fee_lines must be an array");
		}
		List<FeeLineRequest> lines = new ArrayList<>();
		for (JsonNode line : node) {
			if (line == null || !line.isObject()) {
				throw new InvalidTransactionException("fee line must be an object");
			}
			lines.add(new FeeLineRequest(requiredText(line, "name"), money(line.get("amount"), "amount")));
		}
		return List.copyOf(lines);
	}

	private String requiredText(JsonNode node, String name) {
		JsonNode value = node.get(name);
		if (value == null || !value.isString() || value.asString().isBlank() || value.asString().length() > 255) {
			throw new InvalidTransactionException(name + " is required");
		}
		return value.asString();
	}

}
