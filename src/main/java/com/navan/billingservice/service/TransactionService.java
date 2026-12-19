package com.navan.billingservice.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.navan.billingservice.dto.CreateTransactionRequest;
import com.navan.billingservice.exception.DuplicateExternalIdException;
import com.navan.billingservice.exception.TransactionNotFoundException;
import com.navan.billingservice.model.Transaction;
import com.navan.billingservice.dto.FeeLineRequest;
import com.navan.billingservice.dto.TaxLineRequest;
import com.navan.billingservice.dto.TransactionResponse;
import com.navan.billingservice.repository.TransactionRepository;

import tools.jackson.databind.ObjectMapper;

@Service
public class TransactionService {

	private final JdbcTemplate jdbcTemplate;

	private final TransactionRepository transactions;

	private final MetadataValidator metadataValidator;

	private final ObjectMapper objectMapper;

	public TransactionService(
			JdbcTemplate jdbcTemplate,
			TransactionRepository transactions,
			MetadataValidator metadataValidator,
			ObjectMapper objectMapper) {
		this.jdbcTemplate = jdbcTemplate;
		this.transactions = transactions;
		this.metadataValidator = metadataValidator;
		this.objectMapper = objectMapper;
	}

	@Transactional
	public TransactionResponse create(CreateTransactionRequest request) {
		metadataValidator.validate(request.type(), request.metadata());
		Instant now = Instant.now();
		UUID id = insertHeader(request, now);
		if (id == null) {
			throw new DuplicateExternalIdException(existingId(request.externalId()));
		}
		insertTaxLines(id, request.taxLines());
		insertFeeLines(id, request.feeLines());
		return toResponse(id);
	}

	@Transactional(readOnly = true)
	public TransactionResponse get(UUID id) {
		return toResponse(id);
	}

	private TransactionResponse toResponse(UUID id) {
		Transaction transaction = transactions.findById(id).orElseThrow(TransactionNotFoundException::new);
		return TransactionResponse.from(transaction);
	}

	private UUID insertHeader(CreateTransactionRequest request, Instant now) {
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
				request.externalId(),
				request.type(),
				request.currency(),
				Timestamp.from(request.occurredAt()),
				request.total(),
				objectMapper.writeValueAsString(request.metadata()),
				timestamp,
				timestamp);
		return ids.isEmpty() ? null : ids.getFirst();
	}

	private UUID existingId(String externalId) {
		List<UUID> ids = jdbcTemplate.query(
				"SELECT id FROM transactions WHERE external_id = ?",
				(rs, rowNum) -> rs.getObject(1, UUID.class),
				externalId);
		if (ids.isEmpty()) {
			throw new IllegalStateException("duplicate external_id did not match a stored transaction");
		}
		return ids.getFirst();
	}

	private void insertTaxLines(UUID transactionId, List<TaxLineRequest> lines) {
		for (int index = 0; index < lines.size(); index++) {
			TaxLineRequest line = lines.get(index);
			jdbcTemplate.update(
					"""
					INSERT INTO transaction_tax_lines (transaction_id, line_order, name, rate, amount)
					VALUES (?, ?, ?, ?, ?)
					""",
					transactionId,
					index,
					line.name(),
					line.rate(),
					line.amount());
		}
	}

	private void insertFeeLines(UUID transactionId, List<FeeLineRequest> lines) {
		for (int index = 0; index < lines.size(); index++) {
			FeeLineRequest line = lines.get(index);
			jdbcTemplate.update(
					"""
					INSERT INTO transaction_fee_lines (transaction_id, line_order, name, amount)
					VALUES (?, ?, ?, ?)
					""",
					transactionId,
					index,
					line.name(),
					line.amount());
		}
	}

}
