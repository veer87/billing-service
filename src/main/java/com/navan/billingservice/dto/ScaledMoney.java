package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

final class ScaledMoney {

	private ScaledMoney() {
	}

	static BigDecimal amount(BigDecimal value) {
		return value.setScale(2, RoundingMode.UNNECESSARY);
	}

	static String currency(String value) {
		return value.trim().toUpperCase(Locale.ROOT);
	}

	static JsonNode metadata(String type, JsonNode metadata) {
		if (metadata == null || !metadata.isObject()) {
			return metadata;
		}
		ObjectNode copy = ((ObjectNode) metadata).deepCopy();
		switch (type) {
			case "flight" -> put(copy, "fare");
			case "hotel" -> {
				put(copy, "room_rate_per_night");
				JsonNode extras = copy.get("extras");
				if (extras != null && extras.isArray()) {
					for (JsonNode extra : extras) {
						if (extra instanceof ObjectNode extraObject && extra.hasNonNull("amount")) {
							put(extraObject, "amount");
						}
					}
				}
			}
			default -> {
			}
		}
		return copy;
	}

	private static void put(ObjectNode object, String field) {
		JsonNode value = object.get(field);
		if (value == null || !value.isNumber()) {
			return;
		}
		object.put(field, amount(value.decimalValue()));
	}

}
