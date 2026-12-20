package com.navan.billingservice.repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
public class InvoiceJdbcRepository {

	private final JdbcTemplate jdbcTemplate;

	private final ObjectMapper objectMapper;

	public InvoiceJdbcRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
		this.jdbcTemplate = jdbcTemplate;
		this.objectMapper = objectMapper;
	}

	public boolean lockInvoice(UUID id) {
		List<UUID> ids = jdbcTemplate.query(
				"SELECT id FROM invoices WHERE id = ? FOR UPDATE",
				(rs, rowNum) -> rs.getObject("id", UUID.class),
				id);
		return !ids.isEmpty();
	}

	public void deleteSnapshots(UUID invoiceId) {
		jdbcTemplate.update("DELETE FROM invoice_transaction_snapshots WHERE invoice_id = ?", invoiceId);
	}

	public void updateHeader(UUID invoiceId, String currency, BigDecimal total, Instant updatedAt) {
		jdbcTemplate.update(
				"UPDATE invoices SET currency = ?, total = ?, updated_at = ? WHERE id = ?",
				currency,
				total,
				Timestamp.from(updatedAt),
				invoiceId);
	}

	public void deleteInvoice(UUID id) {
		jdbcTemplate.update("DELETE FROM invoices WHERE id = ?", id);
	}

	public List<UUID> findPage(int limit, int offset) {
		return jdbcTemplate.query(
				"""
				SELECT id
				FROM invoices
				ORDER BY created_at DESC, id DESC
				LIMIT ? OFFSET ?
				""",
				(rs, rowNum) -> rs.getObject("id", UUID.class),
				limit,
				offset);
	}

	public long count() {
		Long count = jdbcTemplate.queryForObject("SELECT count(*) FROM invoices", Long.class);
		return count == null ? 0 : count;
	}

	public List<SnapshotTaxLineRow> findTaxLines(List<UUID> snapshotIds) {
		if (snapshotIds.isEmpty()) {
			return List.of();
		}
		String sql = """
				SELECT snapshot_id, line_order, name, rate, amount
				FROM invoice_tax_lines
				WHERE snapshot_id IN (%s)
				ORDER BY snapshot_id, line_order
				""".formatted(placeholders(snapshotIds));
		return jdbcTemplate.query(sql, this::mapTaxLine, snapshotIds.toArray());
	}

	public List<SnapshotFeeLineRow> findFeeLines(List<UUID> snapshotIds) {
		if (snapshotIds.isEmpty()) {
			return List.of();
		}
		String sql = """
				SELECT snapshot_id, line_order, name, amount
				FROM invoice_fee_lines
				WHERE snapshot_id IN (%s)
				ORDER BY snapshot_id, line_order
				""".formatted(placeholders(snapshotIds));
		return jdbcTemplate.query(sql, this::mapFeeLine, snapshotIds.toArray());
	}

	public List<LockedTransaction> lockAll(List<UUID> ids) {
		String placeholders = placeholders(ids);
		String sql = """
				SELECT id, type, currency, total, metadata::text AS metadata
				FROM transactions
				WHERE id IN (%s)
				ORDER BY id
				FOR UPDATE
				""".formatted(placeholders);
		return jdbcTemplate.query(sql, this::mapLocked, ids.toArray());
	}

	public UUID insertInvoice(String currency, BigDecimal total, Instant now) {
		Timestamp timestamp = Timestamp.from(now);
		return insertReturning(
				"""
				INSERT INTO invoices (currency, total, created_at, updated_at)
				VALUES (?, ?, ?, ?)
				RETURNING id
				""",
				currency,
				total,
				timestamp,
				timestamp);
	}

	public UUID insertSnapshot(
			UUID invoiceId,
			UUID transactionId,
			int position,
			String type,
			BigDecimal total,
			JsonNode metadata) {
		return insertReturning(
				"""
				INSERT INTO invoice_transaction_snapshots (
				    invoice_id, transaction_id, position, type, total, metadata
				)
				VALUES (?, ?, ?, ?, ?, ?::jsonb)
				RETURNING id
				""",
				invoiceId,
				transactionId,
				position,
				type,
				total,
				objectMapper.writeValueAsString(metadata));
	}

	public void copyTaxLines(UUID snapshotId, UUID transactionId) {
		jdbcTemplate.update(
				"""
				INSERT INTO invoice_tax_lines (snapshot_id, line_order, name, rate, amount)
				SELECT ?, line_order, name, rate, amount
				FROM transaction_tax_lines
				WHERE transaction_id = ?
				""",
				snapshotId,
				transactionId);
	}

	public void copyFeeLines(UUID snapshotId, UUID transactionId) {
		jdbcTemplate.update(
				"""
				INSERT INTO invoice_fee_lines (snapshot_id, line_order, name, amount)
				SELECT ?, line_order, name, amount
				FROM transaction_fee_lines
				WHERE transaction_id = ?
				""",
				snapshotId,
				transactionId);
	}

	private LockedTransaction mapLocked(ResultSet rs, int rowNum) throws SQLException {
		return new LockedTransaction(
				rs.getObject("id", UUID.class),
				rs.getString("type"),
				rs.getString("currency").trim().toUpperCase(Locale.ROOT),
				rs.getBigDecimal("total"),
				objectMapper.readTree(rs.getString("metadata")));
	}

	private SnapshotTaxLineRow mapTaxLine(ResultSet rs, int rowNum) throws SQLException {
		return new SnapshotTaxLineRow(
				rs.getObject("snapshot_id", UUID.class),
				rs.getInt("line_order"),
				rs.getString("name"),
				rs.getBigDecimal("rate"),
				rs.getBigDecimal("amount"));
	}

	private SnapshotFeeLineRow mapFeeLine(ResultSet rs, int rowNum) throws SQLException {
		return new SnapshotFeeLineRow(
				rs.getObject("snapshot_id", UUID.class),
				rs.getInt("line_order"),
				rs.getString("name"),
				rs.getBigDecimal("amount"));
	}

	private String placeholders(List<UUID> ids) {
		return String.join(", ", Collections.nCopies(ids.size(), "?"));
	}

	private UUID insertReturning(String sql, Object... args) {
		List<UUID> ids = jdbcTemplate.query(sql, (rs, rowNum) -> rs.getObject(1, UUID.class), args);
		if (ids.isEmpty()) {
			throw new IllegalStateException("insert did not return an id");
		}
		return ids.getFirst();
	}

}
