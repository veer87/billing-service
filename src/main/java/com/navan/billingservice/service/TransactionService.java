package com.navan.billingservice.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.navan.billingservice.dto.CreateTransactionRequest;
import com.navan.billingservice.dto.FeeLineRequest;
import com.navan.billingservice.dto.PageResponse;
import com.navan.billingservice.dto.TaxLineRequest;
import com.navan.billingservice.dto.TransactionResponse;
import com.navan.billingservice.dto.UpdateTransactionRequest;
import com.navan.billingservice.exception.BilledTransactionException;
import com.navan.billingservice.exception.DuplicateExternalIdException;
import com.navan.billingservice.exception.TransactionNotFoundException;
import com.navan.billingservice.model.Transaction;
import com.navan.billingservice.model.metadata.TransactionMetadata;
import com.navan.billingservice.repository.TransactionColumnUpdate;
import com.navan.billingservice.repository.TransactionJdbcRepository;
import com.navan.billingservice.repository.TransactionRepository;

import tools.jackson.databind.JsonNode;

@Service
public class TransactionService {

	private static final Logger log = LoggerFactory.getLogger(TransactionService.class);

	private final TransactionJdbcRepository transactionRows;

	private final TransactionRepository transactions;

	private final MetadataValidator metadataValidator;

	private final TransactionPatchParser patches;

	public TransactionService(
			TransactionJdbcRepository transactionRows,
			TransactionRepository transactions,
			MetadataValidator metadataValidator,
			TransactionPatchParser patches) {
		this.transactionRows = transactionRows;
		this.transactions = transactions;
		this.metadataValidator = metadataValidator;
		this.patches = patches;
	}

	@Transactional
	public TransactionResponse create(CreateTransactionRequest request) {
		String currency = CurrencyCodes.require(request.currency());
		BigDecimal total = MoneyRules.money(request.total());
		List<TaxLineRequest> taxLines = scaleTax(request.taxLines());
		List<FeeLineRequest> feeLines = scaleFees(request.feeLines());
		TransactionMetadata metadata = metadataValidator.toModel(request.type(), request.metadata());
		Instant now = Instant.now();
		Optional<UUID> insertedId = transactionRows.insertHeader(
				request.externalId(),
				request.type(),
				currency,
				request.occurredAt(),
				total,
				metadata,
				now);
		if (insertedId.isEmpty()) {
			throw new DuplicateExternalIdException(existingId(request.externalId()));
		}
		UUID id = insertedId.get();
		log.debug("operation=transaction.create resourceId={}", id);
		insertTaxLines(id, taxLines);
		insertFeeLines(id, feeLines);
		return load(id);
	}

	@Transactional(readOnly = true)
	public TransactionResponse get(UUID id) {
		return load(id);
	}

	@Transactional(readOnly = true)
	public PageResponse<TransactionResponse> list(int limit, int offset) {
		long total = transactionRows.count();
		List<UUID> ids = transactionRows.findPage(limit, offset);
		return new PageResponse<>(loadAll(ids), limit, offset, total);
	}

	@Transactional
	public TransactionResponse patch(UUID id, JsonNode body) {
		log.debug("operation=transaction.patch resourceId={}", id);
		String type = transactionRows.lockType(id).orElseThrow(TransactionNotFoundException::new);
		if (transactionRows.referencedBySnapshot(id)) {
			throw new BilledTransactionException();
		}
		UpdateTransactionRequest request = patches.parse(body, type);
		TransactionMetadata metadata = request.metadataPresent()
				? metadataValidator.toModel(type, request.metadata())
				: null;
		boolean linesChanged = request.taxLinesPresent() || request.feeLinesPresent();
		boolean columnsChanged = request.currencyPresent()
				|| request.occurredAtPresent()
				|| request.totalPresent()
				|| request.metadataPresent();
		if (columnsChanged || linesChanged) {
			transactionRows.update(id, new TransactionColumnUpdate(
					request.currency(),
					request.occurredAt(),
					request.total(),
					metadata,
					request.currencyPresent(),
					request.occurredAtPresent(),
					request.totalPresent(),
					request.metadataPresent(),
					true,
					Instant.now()));
		}
		if (request.taxLinesPresent()) {
			transactionRows.deleteTaxLines(id);
			insertTaxLines(id, request.taxLines());
		}
		if (request.feeLinesPresent()) {
			transactionRows.deleteFeeLines(id);
			insertFeeLines(id, request.feeLines());
		}
		return load(id);
	}

	@Transactional
	public void delete(UUID id) {
		log.debug("operation=transaction.delete resourceId={}", id);
		if (transactionRows.lockType(id).isEmpty()) {
			throw new TransactionNotFoundException();
		}
		if (transactionRows.referencedBySnapshot(id)) {
			throw new BilledTransactionException();
		}
		transactionRows.delete(id);
	}

	private UUID existingId(String externalId) {
		return transactionRows.findIdByExternalId(externalId)
				.orElseThrow(() -> new IllegalStateException("duplicate external_id did not match a stored transaction"));
	}

	private List<TaxLineRequest> scaleTax(List<TaxLineRequest> lines) {
		return lines.stream()
				.map(line -> new TaxLineRequest(line.name(), MoneyRules.rate(line.rate()), MoneyRules.money(line.amount())))
				.toList();
	}

	private List<FeeLineRequest> scaleFees(List<FeeLineRequest> lines) {
		return lines.stream()
				.map(line -> new FeeLineRequest(line.name(), MoneyRules.money(line.amount())))
				.toList();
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

	private List<TransactionResponse> loadAll(List<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		Map<UUID, Transaction> byId = new HashMap<>();
		for (Transaction transaction : transactions.findByIdIn(ids)) {
			byId.put(transaction.getId(), transaction);
		}
		List<TransactionResponse> items = new ArrayList<>();
		for (UUID id : ids) {
			items.add(TransactionResponse.from(byId.get(id)));
		}
		return List.copyOf(items);
	}

	private TransactionResponse load(UUID id) {
		Transaction transaction = transactions.findById(id).orElseThrow(TransactionNotFoundException::new);
		return TransactionResponse.from(transaction);
	}

}
