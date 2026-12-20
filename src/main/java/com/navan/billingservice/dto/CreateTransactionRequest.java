package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.navan.billingservice.dto.metadata.TransactionMetadata;
import com.navan.billingservice.exception.InvalidTransactionException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

@JsonDeserialize(using = CreateTransactionRequest.Deserializer.class)
public record CreateTransactionRequest(
		@NotBlank @Size(max = 32) String type,
		@NotBlank @Size(max = 255) String externalId,
		@NotBlank @Size(min = 3, max = 3) String currency,
		@NotNull Instant occurredAt,
		@NotNull BigDecimal total,
		@NotNull List<@Valid TaxLineRequest> taxLines,
		@NotNull List<@Valid FeeLineRequest> feeLines,
		@NotNull @Valid TransactionMetadata metadata) {

	static final class Deserializer extends ValueDeserializer<CreateTransactionRequest> {

		@Override
		public CreateTransactionRequest deserialize(tools.jackson.core.JsonParser parser, DeserializationContext context)
				throws JacksonException {
			JsonNode body = context.readTree(parser);
			if (body == null || !body.isObject()) {
				return context.reportInputMismatch(CreateTransactionRequest.class, "body must be an object");
			}
			String type = text(body.get("type"));
			TransactionMetadata metadata = metadata(context, type, body.get("metadata"));
			JavaType taxLines = context.getTypeFactory().constructCollectionType(List.class, TaxLineRequest.class);
			JavaType feeLines = context.getTypeFactory().constructCollectionType(List.class, FeeLineRequest.class);
			return new CreateTransactionRequest(
					type,
					text(body.get("external_id")),
					text(body.get("currency")),
					value(context, body.get("occurred_at"), Instant.class),
					value(context, body.get("total"), BigDecimal.class),
					value(context, body.get("tax_lines"), taxLines),
					value(context, body.get("fee_lines"), feeLines),
					metadata);
		}

		private static TransactionMetadata metadata(DeserializationContext context, String type, JsonNode node)
				throws JacksonException {
			if (type != null && !MetadataDocuments.known(type)) {
				return context.reportInputMismatch(CreateTransactionRequest.class, "unknown type");
			}
			if (node == null || node.isNull() || type == null) {
				return null;
			}
			try {
				return MetadataDocuments.read(type, node, context);
			}
			catch (InvalidTransactionException ex) {
				return context.reportInputMismatch(CreateTransactionRequest.class, ex.getMessage());
			}
		}

		private static String text(JsonNode node) {
			if (node == null || node.isNull() || !node.isString()) {
				return null;
			}
			return node.asString();
		}

		private static <T> T value(DeserializationContext context, JsonNode node, Class<T> type) throws JacksonException {
			if (node == null || node.isNull()) {
				return null;
			}
			return context.readTreeAsValue(node, type);
		}

		private static <T> T value(DeserializationContext context, JsonNode node, JavaType type) throws JacksonException {
			if (node == null || node.isNull()) {
				return null;
			}
			return context.readTreeAsValue(node, type);
		}

	}

}
