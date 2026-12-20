package com.navan.billingservice.repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.navan.billingservice.model.metadata.TransactionMetadata;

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
			TransactionMetadata metadata,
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

	public Optional<String> lockType(UUID id) {
		List<String> types = jdbcTemplate.query(
				"SELECT type FROM transactions WHERE id = ? FOR UPDATE",
				(rs, rowNum) -> rs.getString("type"),
				id);
		return types.stream().findFirst();
	}

	public boolean referencedBySnapshot(UUID transactionId) {
		Boolean referenced = jdbcTemplate.queryForObject(
				"SELECT EXISTS (SELECT 1 FROM invoice_transaction_snapshots WHERE transaction_id = ?)",
				Boolean.class,
				transactionId);
		return Boolean.TRUE.equals(referenced);
	}

	public void update(UUID id, TransactionColumnUpdate update) {
		List<String> assignments = new ArrayList<>();
		List<Object> args = new ArrayList<>();
		if (update.currencyPresent()) {
			assignments.add("currency = ?");
			args.add(update.currency());
		}
		if (update.occurredAtPresent()) {
			assignments.add("occurred_at = ?");
			args.add(Timestamp.from(update.occurredAt()));
		}
		if (update.totalPresent()) {
			assignments.add("total = ?");
			args.add(update.total());
		}
		if (update.metadataPresent()) {
			assignments.add("metadata = ?::jsonb");
			args.add(objectMapper.writeValueAsString(update.metadata()));
		}
		if (update.touchUpdatedAt()) {
			assignments.add("updated_at = ?");
			args.add(Timestamp.from(update.updatedAt()));
		}
		if (assignments.isEmpty()) {
			return;
		}
		args.add(id);
		jdbcTemplate.update(
				"UPDATE transactions SET " + String.join(", ", assignments) + " WHERE id = ?",
				args.toArray());
	}

	public void deleteTaxLines(UUID transactionId) {
		jdbcTemplate.update("DELETE FROM transaction_tax_lines WHERE transaction_id = ?", transactionId);
	}

	public void deleteFeeLines(UUID transactionId) {
		jdbcTemplate.update("DELETE FROM transaction_fee_lines WHERE transaction_id = ?", transactionId);
	}

	public void delete(UUID id) {
		jdbcTemplate.update("DELETE FROM transactions WHERE id = ?", id);
	}

	public List<UUID> findPage(int limit, int offset) {
		return jdbcTemplate.query(
				"""
				SELECT id
				FROM transactions
				ORDER BY occurred_at DESC, id DESC
				LIMIT ? OFFSET ?
				""",
				(rs, rowNum) -> rs.getObject("id", UUID.class),
				limit,
				offset);
	}

	public long count() {
		Long count = jdbcTemplate.queryForObject("SELECT count(*) FROM transactions", Long.class);
		return count == null ? 0 : count;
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
