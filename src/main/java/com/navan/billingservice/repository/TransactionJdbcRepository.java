package com.navan.billingservice.repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
public class TransactionJdbcRepository {

	private final JdbcTemplate jdbcTemplate;

	private final ObjectMapper objectMapper;

	public TransactionJdbcRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
		this.jdbcTemplate = jdbcTemplate;
		this.objectMapper = objectMapper;
	}

	public Optional<UUID> insertHeader(
			String externalId,
			String type,
			String currency,
			Instant occurredAt,
			BigDecimal total,
			JsonNode metadata,
			Instant now) {
		Timestamp timestamp = Timestamp.from(now);
		List<UUID> ids = jdbcTemplate.query(
				"""
				INSERT INTO transactions (
				    external_id, type, currency, occurred_at, total, metadata, created_at, updated_at
				)
				VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?)
				ON CONFLICT (external_id) DO NOTHING
				RETURNING id
				""",
				(rs, rowNum) -> rs.getObject(1, UUID.class),
				externalId,
				type,
				currency,
				Timestamp.from(occurredAt),
				total,
				objectMapper.writeValueAsString(metadata),
				timestamp,
				timestamp);
		return ids.stream().findFirst();
	}

	public Optional<UUID> findIdByExternalId(String externalId) {
		List<UUID> ids = jdbcTemplate.query(
				"SELECT id FROM transactions WHERE external_id = ?",
				(rs, rowNum) -> rs.getObject(1, UUID.class),
				externalId);
		return ids.stream().findFirst();
	}

	public void insertTaxLine(UUID transactionId, int lineOrder, String name, BigDecimal rate, BigDecimal amount) {
		jdbcTemplate.update(
				"""
				INSERT INTO transaction_tax_lines (transaction_id, line_order, name, rate, amount)
				VALUES (?, ?, ?, ?, ?)
				""",
				transactionId,
				lineOrder,
				name,
				rate,
				amount);
	}

	public void insertFeeLine(UUID transactionId, int lineOrder, String name, BigDecimal amount) {
		jdbcTemplate.update(
				"""
				INSERT INTO transaction_fee_lines (transaction_id, line_order, name, amount)
				VALUES (?, ?, ?, ?)
				""",
				transactionId,
				lineOrder,
				name,
				amount);
	}

}
