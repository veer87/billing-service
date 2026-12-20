package com.navan.billingservice.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.navan.billingservice.exception.InvalidTransactionException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@Component
public class MetadataValidator {

	private static final Set<String> FEE_KINDS = Set.of("trip_fee", "agent_call_fee");

	public void validate(String type, JsonNode metadata) {
		if (metadata == null || !metadata.isObject() || metadata.isEmpty()) {
			throw new InvalidTransactionException("metadata is empty");
		}
		switch (type) {
			case "flight" -> flight(metadata);
			case "hotel" -> hotel(metadata);
			case "rail" -> rail(metadata);
			case "navan_fee" -> navanFee(metadata);
			default -> throw new InvalidTransactionException("unknown type");
		}
		scaleStoredMoney(type, metadata);
	}

	private void flight(JsonNode metadata) {
		text(metadata, "origin");
		text(metadata, "destination");
		number(metadata, "fare");
		JsonNode coupons = array(metadata, "coupons");
		for (JsonNode coupon : coupons) {
			requireObject(coupon, "coupon");
			text(coupon, "flight_number");
			text(coupon, "from");
			text(coupon, "to");
			instant(coupon, "departure");
			instant(coupon, "arrival");
		}
	}

	private void hotel(JsonNode metadata) {
		text(metadata, "name");
		JsonNode address = childObject(metadata, "address");
		text(address, "street");
		text(address, "city");
		text(address, "country");
		localDate(metadata, "check_in");
		localDate(metadata, "check_out");
		integral(metadata, "nights");
		number(metadata, "room_rate_per_night");
		JsonNode extras = metadata.get("extras");
		if (extras == null || extras.isNull()) {
			return;
		}
		if (!extras.isArray()) {
			throw new InvalidTransactionException("extras must be an array");
		}
		for (JsonNode extra : extras) {
			requireObject(extra, "extra");
			text(extra, "name");
			if (extra.hasNonNull("amount")) {
				number(extra, "amount");
			}
		}
	}

	private void rail(JsonNode metadata) {
		JsonNode legs = array(metadata, "legs");
		for (JsonNode leg : legs) {
			requireObject(leg, "leg");
			text(leg, "origin");
			text(leg, "destination");
			instant(leg, "departure");
			instant(leg, "arrival");
		}
	}

	private void navanFee(JsonNode metadata) {
		String feeKind = text(metadata, "fee_kind");
		if (!FEE_KINDS.contains(feeKind)) {
			throw new InvalidTransactionException("unknown fee_kind");
		}
	}

	private JsonNode childObject(JsonNode node, String name) {
		JsonNode value = node.get(name);
		if (value == null || !value.isObject()) {
			throw new InvalidTransactionException(name + " must be an object");
		}
		return value;
	}

	private void requireObject(JsonNode node, String name) {
		if (node == null || !node.isObject()) {
			throw new InvalidTransactionException(name + " must be an object");
		}
	}

	private JsonNode array(JsonNode node, String name) {
		JsonNode value = node.get(name);
		if (value == null || !value.isArray() || value.isEmpty()) {
			throw new InvalidTransactionException(name + " is required");
		}
		return value;
	}

	private String text(JsonNode node, String name) {
		JsonNode value = node.get(name);
		if (value == null || !value.isString() || value.asString().isBlank()) {
			throw new InvalidTransactionException(name + " is required");
		}
		return value.asString();
	}

	private void number(JsonNode node, String name) {
		JsonNode value = node.get(name);
		if (value == null || !value.isNumber()) {
			throw new InvalidTransactionException(name + " is required");
		}
		MoneyRules.money(value.decimalValue());
	}

	private void scaleStoredMoney(String type, JsonNode metadata) {
		if (!(metadata instanceof ObjectNode object)) {
			return;
		}
		switch (type) {
			case "flight" -> putMoney(object, "fare");
			case "hotel" -> {
				putMoney(object, "room_rate_per_night");
				JsonNode extras = object.get("extras");
				if (extras != null && extras.isArray()) {
					for (JsonNode extra : extras) {
						if (extra instanceof ObjectNode extraObject && extra.hasNonNull("amount")) {
							putMoney(extraObject, "amount");
						}
					}
				}
			}
			default -> {
			}
		}
	}

	private void putMoney(ObjectNode object, String field) {
		object.put(field, MoneyRules.money(object.get(field).decimalValue()));
	}

	private void integral(JsonNode node, String name) {
		JsonNode value = node.get(name);
		if (value == null || !value.isIntegralNumber()) {
			throw new InvalidTransactionException(name + " is required");
		}
	}

	private void instant(JsonNode node, String name) {
		try {
			Instant.parse(text(node, name));
		}
		catch (DateTimeParseException ex) {
			throw new InvalidTransactionException(name + " must be an instant");
		}
	}

	private void localDate(JsonNode node, String name) {
		try {
			LocalDate.parse(text(node, name));
		}
		catch (DateTimeParseException ex) {
			throw new InvalidTransactionException(name + " must be a date");
		}
	}

}
