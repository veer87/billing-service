package com.navan.billingservice.dto;

import java.util.Set;

import org.springframework.stereotype.Component;

import com.navan.billingservice.dto.metadata.FlightMetadata;
import com.navan.billingservice.dto.metadata.HotelMetadata;
import com.navan.billingservice.dto.metadata.NavanFeeMetadata;
import com.navan.billingservice.dto.metadata.RailMetadata;
import com.navan.billingservice.dto.metadata.TransactionMetadata;
import com.navan.billingservice.exception.InvalidTransactionException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class MetadataDocuments {

	private static final Set<String> TYPES = Set.of("flight", "hotel", "rail", "navan_fee");

	private static final Set<String> FLIGHT = Set.of("origin", "destination", "fare", "coupons");

	private static final Set<String> COUPON = Set.of("flight_number", "carrier", "from", "to", "departure", "arrival");

	private static final Set<String> HOTEL = Set.of(
			"name", "address", "check_in", "check_out", "nights", "room_rate_per_night", "extras");

	private static final Set<String> ADDRESS = Set.of("street", "city", "country", "postal_code");

	private static final Set<String> EXTRA = Set.of("name", "amount");

	private static final Set<String> RAIL = Set.of("legs");

	private static final Set<String> LEG = Set.of("origin", "destination", "departure", "arrival", "train_number", "class");

	private static final Set<String> FEE = Set.of("fee_kind", "description", "related_external_id");

	private final ObjectMapper objectMapper;

	public MetadataDocuments(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public static boolean known(String type) {
		return TYPES.contains(type);
	}

	public TransactionMetadata read(String type, JsonNode node) {
		prepare(type, node);
		try {
			return bind(type, objectMapper.treeToValue(node, dtoClass(type)));
		}
		catch (JacksonException ex) {
			throw new InvalidTransactionException("metadata is invalid");
		}
	}

	public static TransactionMetadata read(String type, JsonNode node, DeserializationContext context) {
		prepare(type, node);
		try {
			return bind(type, context.readTreeAsValue(node, dtoClass(type)));
		}
		catch (JacksonException ex) {
			throw new InvalidTransactionException("metadata is invalid");
		}
	}

	private static Class<?> dtoClass(String type) {
		return switch (type) {
			case "flight" -> FlightMetadata.class;
			case "hotel" -> HotelMetadata.class;
			case "rail" -> RailMetadata.class;
			case "navan_fee" -> NavanFeeMetadata.class;
			default -> throw new InvalidTransactionException("unknown type");
		};
	}

	private static TransactionMetadata bind(String type, Object value) {
		if (!(value instanceof TransactionMetadata metadata) || !matches(type, metadata)) {
			throw new InvalidTransactionException("unknown type");
		}
		return metadata;
	}

	private static boolean matches(String type, TransactionMetadata metadata) {
		return switch (type) {
			case "flight" -> metadata instanceof FlightMetadata;
			case "hotel" -> metadata instanceof HotelMetadata;
			case "rail" -> metadata instanceof RailMetadata;
			case "navan_fee" -> metadata instanceof NavanFeeMetadata;
			default -> false;
		};
	}

	private static void prepare(String type, JsonNode node) {
		if (!known(type)) {
			throw new InvalidTransactionException("unknown type");
		}
		if (node == null || node.isNull() || !node.isObject() || node.isEmpty()) {
			throw new InvalidTransactionException("metadata is empty");
		}
		if ("hotel".equals(type)) {
			JsonNode nights = node.get("nights");
			if (nights != null && !nights.isNull() && !nights.isIntegralNumber()) {
				throw new InvalidTransactionException("nights is required");
			}
		}
		rejectUnknown(type, node);
	}

	private static void rejectUnknown(String type, JsonNode node) {
		switch (type) {
			case "flight" -> {
				allow(node, FLIGHT);
				allowEach(node.get("coupons"), COUPON);
			}
			case "hotel" -> {
				allow(node, HOTEL);
				JsonNode address = node.get("address");
				if (address != null && address.isObject()) {
					allow(address, ADDRESS);
				}
				allowEach(node.get("extras"), EXTRA);
			}
			case "rail" -> {
				allow(node, RAIL);
				allowEach(node.get("legs"), LEG);
			}
			case "navan_fee" -> allow(node, FEE);
			default -> throw new InvalidTransactionException("unknown type");
		}
	}

	private static void allowEach(JsonNode nodes, Set<String> names) {
		if (nodes == null || !nodes.isArray()) {
			return;
		}
		for (JsonNode node : nodes) {
			allow(node, names);
		}
	}

	private static void allow(JsonNode node, Set<String> names) {
		if (node == null || !node.isObject()) {
			return;
		}
		for (String name : node.propertyNames()) {
			if (!names.contains(name)) {
				throw new InvalidTransactionException(name + " is unknown");
			}
		}
	}

}
