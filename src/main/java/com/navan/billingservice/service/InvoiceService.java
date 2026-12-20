package com.navan.billingservice.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.navan.billingservice.dto.CreateInvoiceRequest;
import com.navan.billingservice.dto.FeeLineResponse;
import com.navan.billingservice.dto.InvoiceResponse;
import com.navan.billingservice.dto.MetadataDocuments;
import com.navan.billingservice.dto.PageResponse;
import com.navan.billingservice.dto.TaxLineResponse;
import com.navan.billingservice.dto.metadata.TransactionMetadata;
import com.navan.billingservice.exception.InvalidInvoiceException;
import com.navan.billingservice.exception.InvoiceConflictException;
import com.navan.billingservice.exception.InvoiceNotFoundException;
import com.navan.billingservice.exception.TransactionNotFoundException;
import com.navan.billingservice.model.Invoice;
import com.navan.billingservice.model.InvoiceTransactionSnapshot;
import com.navan.billingservice.repository.InvoiceJdbcRepository;
import com.navan.billingservice.repository.InvoiceRepository;
import com.navan.billingservice.repository.LockedTransaction;
import com.navan.billingservice.repository.SnapshotFeeLineRow;
import com.navan.billingservice.repository.SnapshotTaxLineRow;

@Service
public class InvoiceService {

	private static final Logger log = LoggerFactory.getLogger(InvoiceService.class);

	private final InvoiceJdbcRepository invoiceRows;

	private final InvoiceRepository invoices;

	private final MetadataDocuments metadataDocuments;

	public InvoiceService(
			InvoiceJdbcRepository invoiceRows,
			InvoiceRepository invoices,
			MetadataDocuments metadataDocuments) {
		this.invoiceRows = invoiceRows;
		this.invoices = invoices;
		this.metadataDocuments = metadataDocuments;
	}

	@Transactional
	public InvoiceResponse create(CreateInvoiceRequest request) {
		List<UUID> ids = memberIds(request);
		rejectDuplicates(ids);
		Map<UUID, LockedTransaction> locked = lockMembers(ids);
		String currency = singleCurrency(ids, locked);
		BigDecimal total = sumTotals(ids, locked);
		Instant now = Instant.now();
		UUID invoiceId = invoiceRows.insertInvoice(currency, total, now);
		log.debug("operation=invoice.create resourceId={}", invoiceId);
		copySnapshots(invoiceId, ids, locked);
		return response(load(invoiceId));
	}

	@Transactional(readOnly = true)
	public InvoiceResponse get(UUID id) {
		return response(load(id));
	}

	@Transactional(readOnly = true)
	public PageResponse<InvoiceResponse> list(int limit, int offset) {
		long total = invoiceRows.count();
		List<UUID> ids = invoiceRows.findPage(limit, offset);
		return new PageResponse<>(loadAll(ids), limit, offset, total);
	}

	@Transactional
	public InvoiceResponse replace(UUID invoiceId, CreateInvoiceRequest request) {
		log.debug("operation=invoice.replace resourceId={}", invoiceId);
		List<UUID> ids = memberIds(request);
		rejectDuplicates(ids);
		if (!invoiceRows.lockInvoice(invoiceId)) {
			throw new InvoiceNotFoundException();
		}
		Map<UUID, LockedTransaction> locked = lockMembers(ids);
		String currency = singleCurrency(ids, locked);
		BigDecimal total = sumTotals(ids, locked);
		invoiceRows.deleteSnapshots(invoiceId);
		copySnapshots(invoiceId, ids, locked);
		invoiceRows.updateHeader(invoiceId, currency, total, Instant.now());
		return response(invoices.findFreshById(invoiceId).orElseThrow(InvoiceNotFoundException::new));
	}

	@Transactional
	public void delete(UUID id) {
		log.debug("operation=invoice.delete resourceId={}", id);
		if (!invoiceRows.lockInvoice(id)) {
			throw new InvoiceNotFoundException();
		}
		invoiceRows.deleteInvoice(id);
	}

	private List<UUID> memberIds(CreateInvoiceRequest request) {
		boolean singular = request.transactionId() != null;
		boolean plural = request.transactionIds() != null;
		if (singular && plural) {
			throw new InvalidInvoiceException("send transaction_id or transaction_ids");
		}
		if (singular) {
			return List.of(request.transactionId());
		}
		if (!plural || request.transactionIds().isEmpty()) {
			throw new InvalidInvoiceException("invoice needs a transaction");
		}
		if (request.transactionIds().contains(null)) {
			throw new InvalidInvoiceException("transaction id is required");
		}
		return List.copyOf(request.transactionIds());
	}

	private void rejectDuplicates(List<UUID> ids) {
		Set<UUID> seen = new HashSet<>();
		for (UUID id : ids) {
			if (!seen.add(id)) {
				throw new InvoiceConflictException("duplicate_transaction_id");
			}
		}
	}

	private Map<UUID, LockedTransaction> lockMembers(List<UUID> ids) {
		Map<UUID, LockedTransaction> locked = index(invoiceRows.lockAll(ids));
		if (locked.size() != ids.size()) {
			throw new TransactionNotFoundException();
		}
		return locked;
	}

	private List<InvoiceResponse> loadAll(List<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		Map<UUID, Invoice> byId = new HashMap<>();
		for (Invoice invoice : invoices.findByIdIn(ids)) {
			byId.put(invoice.getId(), invoice);
		}
		List<UUID> snapshotIds = new ArrayList<>();
		for (Invoice invoice : byId.values()) {
			for (InvoiceTransactionSnapshot snapshot : invoice.getSnapshots()) {
				snapshotIds.add(snapshot.getId());
			}
		}
		Map<UUID, List<TaxLineResponse>> taxLines = new HashMap<>();
		for (SnapshotTaxLineRow line : invoiceRows.findTaxLines(snapshotIds)) {
			taxLines.computeIfAbsent(line.snapshotId(), id -> new ArrayList<>())
					.add(TaxLineResponse.of(line.name(), line.rate(), line.amount()));
		}
		Map<UUID, List<FeeLineResponse>> feeLines = new HashMap<>();
		for (SnapshotFeeLineRow line : invoiceRows.findFeeLines(snapshotIds)) {
			feeLines.computeIfAbsent(line.snapshotId(), id -> new ArrayList<>())
					.add(FeeLineResponse.of(line.name(), line.amount()));
		}
		Map<UUID, TransactionMetadata> metadata = new HashMap<>();
		for (Invoice invoice : byId.values()) {
			metadata.putAll(metadata(invoice));
		}
		List<InvoiceResponse> items = new ArrayList<>();
		for (UUID id : ids) {
			items.add(InvoiceResponse.from(byId.get(id), taxLines, feeLines, metadata));
		}
		return List.copyOf(items);
	}

	private InvoiceResponse response(Invoice invoice) {
		return InvoiceResponse.from(invoice, metadata(invoice));
	}

	private Map<UUID, TransactionMetadata> metadata(Invoice invoice) {
		Map<UUID, TransactionMetadata> metadata = new LinkedHashMap<>();
		for (InvoiceTransactionSnapshot snapshot : invoice.getSnapshots()) {
			metadata.put(snapshot.getId(), metadataDocuments.read(snapshot.getType(), snapshot.getMetadata()));
		}
		return metadata;
	}

	private Map<UUID, LockedTransaction> index(List<LockedTransaction> locked) {
		Map<UUID, LockedTransaction> byId = new LinkedHashMap<>();
		for (LockedTransaction transaction : locked) {
			byId.put(transaction.id(), transaction);
		}
		return byId;
	}

	private String singleCurrency(List<UUID> ids, Map<UUID, LockedTransaction> locked) {
		String currency = locked.get(ids.getFirst()).currency();
		for (UUID id : ids) {
			if (!currency.equals(locked.get(id).currency())) {
				throw new InvoiceConflictException("mixed_currency");
			}
		}
		return currency;
	}

	private BigDecimal sumTotals(List<UUID> ids, Map<UUID, LockedTransaction> locked) {
		BigDecimal total = BigDecimal.ZERO;
		for (UUID id : ids) {
			total = total.add(locked.get(id).total());
		}
		return total;
	}

	private void copySnapshots(UUID invoiceId, List<UUID> ids, Map<UUID, LockedTransaction> locked) {
		for (int position = 0; position < ids.size(); position++) {
			LockedTransaction transaction = locked.get(ids.get(position));
			UUID snapshotId = invoiceRows.insertSnapshot(
					invoiceId,
					transaction.id(),
					position,
					transaction.type(),
					transaction.total(),
					transaction.metadata());
			invoiceRows.copyTaxLines(snapshotId, transaction.id());
			invoiceRows.copyFeeLines(snapshotId, transaction.id());
		}
	}

	private Invoice load(UUID id) {
		return invoices.findById(id).orElseThrow(InvoiceNotFoundException::new);
	}

}
