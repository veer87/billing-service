package com.navan.billingservice.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.navan.billingservice.dto.CreateTransactionRequest;
import com.navan.billingservice.dto.FeeLineRequest;
import com.navan.billingservice.dto.TaxLineRequest;
import com.navan.billingservice.dto.TransactionResponse;
import com.navan.billingservice.exception.DuplicateExternalIdException;
import com.navan.billingservice.exception.TransactionNotFoundException;
import com.navan.billingservice.model.Transaction;
import com.navan.billingservice.repository.TransactionJdbcRepository;
import com.navan.billingservice.repository.TransactionRepository;

@Service
public class TransactionService {

	private final TransactionJdbcRepository transactionRows;

	private final TransactionRepository transactions;

	private final MetadataValidator metadataValidator;

	public TransactionService(
			TransactionJdbcRepository transactionRows,
			TransactionRepository transactions,
			MetadataValidator metadataValidator) {
		this.transactionRows = transactionRows;
		this.transactions = transactions;
		this.metadataValidator = metadataValidator;
	}

	@Transactional
	public TransactionResponse create(CreateTransactionRequest request) {
		metadataValidator.validate(request.type(), request.metadata());
		Instant now = Instant.now();
		Optional<UUID> insertedId = transactionRows.insertHeader(
				request.externalId(),
				request.type(),
				request.currency(),
				request.occurredAt(),
				request.total(),
				request.metadata(),
				now);
		if (insertedId.isEmpty()) {
			throw new DuplicateExternalIdException(existingId(request.externalId()));
		}
		UUID id = insertedId.get();
		insertTaxLines(id, request.taxLines());
		insertFeeLines(id, request.feeLines());
		return load(id);
	}

	@Transactional(readOnly = true)
	public TransactionResponse get(UUID id) {
		return load(id);
	}

	private UUID existingId(String externalId) {
		return transactionRows.findIdByExternalId(externalId)
				.orElseThrow(() -> new IllegalStateException("duplicate external_id did not match a stored transaction"));
	}

	private void insertTaxLines(UUID transactionId, List<TaxLineRequest> lines) {
		for (int index = 0; index < lines.size(); index++) {
			TaxLineRequest line = lines.get(index);
			transactionRows.insertTaxLine(transactionId, index, line.name(), line.rate(), line.amount());
		}
	}

	private void insertFeeLines(UUID transactionId, List<FeeLineRequest> lines) {
		for (int index = 0; index < lines.size(); index++) {
			FeeLineRequest line = lines.get(index);
			transactionRows.insertFeeLine(transactionId, index, line.name(), line.amount());
		}
	}

	private TransactionResponse load(UUID id) {
		Transaction transaction = transactions.findById(id).orElseThrow(TransactionNotFoundException::new);
		return TransactionResponse.from(transaction);
	}

}
