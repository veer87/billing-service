package com.navan.billingservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.navan.billingservice.dto.CreateTransactionRequest;
import com.navan.billingservice.dto.FeeLineRequest;
import com.navan.billingservice.dto.TaxLineRequest;
import com.navan.billingservice.dto.TransactionResponse;
import com.navan.billingservice.dto.UpdateTransactionRequest;
import com.navan.billingservice.dto.metadata.NavanFeeMetadata;
import com.navan.billingservice.exception.BilledTransactionException;
import com.navan.billingservice.exception.DuplicateExternalIdException;
import com.navan.billingservice.exception.TransactionNotFoundException;
import com.navan.billingservice.model.Transaction;
import com.navan.billingservice.model.metadata.FlightMetadata;
import com.navan.billingservice.repository.TransactionColumnUpdate;
import com.navan.billingservice.repository.TransactionJdbcRepository;
import com.navan.billingservice.repository.TransactionRepository;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class TransactionServiceTest {

	private static final Instant OCCURRED_AT = Instant.parse("2026-03-01T08:30:00Z");

	private final TransactionJdbcRepository transactionRows = mock(TransactionJdbcRepository.class);

	private final TransactionRepository transactions = mock(TransactionRepository.class);

	private final MetadataValidator metadataValidator = mock(MetadataValidator.class);

	private final TransactionPatchParser patches = mock(TransactionPatchParser.class);

	private final TransactionService service = new TransactionService(
			transactionRows,
			transactions,
			metadataValidator,
			patches);

	@Test
	void createScalesMoneyAndStoresLines() {
		UUID id = UUID.randomUUID();
		NavanFeeMetadata metadata = new NavanFeeMetadata("trip_fee", "Support", null);
		FlightMetadata stored = new FlightMetadata("DUB", "LHR", new BigDecimal("10.00"), List.of());
		when(metadataValidator.toModel("flight", metadata)).thenReturn(stored);
		Transaction storedTransaction = storedTransaction(id);
		when(transactionRows.insertHeader(any(), any(), any(), any(), any(), any(), any())).thenReturn(Optional.of(id));
		when(transactions.findById(id)).thenReturn(Optional.of(storedTransaction));

		TransactionResponse created = service.create(new CreateTransactionRequest(
				"flight",
				"flt-1",
				"eur",
				OCCURRED_AT,
				new BigDecimal("10.5"),
				List.of(
						new TaxLineRequest("VAT", null, new BigDecimal("1.2")),
						new TaxLineRequest("City", new BigDecimal("0.100000"), new BigDecimal("2"))),
				List.of(new FeeLineRequest("YQ", new BigDecimal("3"))),
				metadata));

		assertThat(created.id()).isEqualTo(id);
		assertThat(created.currency()).isEqualTo("EUR");
		verify(transactionRows).insertHeader(
				eq("flt-1"),
				eq("flight"),
				eq("EUR"),
				eq(OCCURRED_AT),
				eq(new BigDecimal("10.50")),
				eq(stored),
				any());
		verify(transactionRows).insertTaxLine(id, 0, "VAT", null, new BigDecimal("1.20"));
		verify(transactionRows).insertTaxLine(id, 1, "City", new BigDecimal("0.100000"), new BigDecimal("2.00"));
		verify(transactionRows).insertFeeLine(id, 0, "YQ", new BigDecimal("3.00"));
	}

	@Test
	void createRejectsADuplicateExternalId() {
		UUID existingId = UUID.randomUUID();
		when(transactionRows.insertHeader(any(), any(), any(), any(), any(), any(), any())).thenReturn(Optional.empty());
		when(transactionRows.findIdByExternalId("flt-1")).thenReturn(Optional.of(existingId));
		when(metadataValidator.toModel(any(), any())).thenReturn(new FlightMetadata("DUB", "LHR", new BigDecimal("1.00"), List.of()));

		assertThatThrownBy(() -> service.create(request()))
				.isInstanceOf(DuplicateExternalIdException.class)
				.extracting(ex -> ((DuplicateExternalIdException) ex).existingId())
				.isEqualTo(existingId);
		verify(transactionRows, never()).insertTaxLine(any(), any(int.class), any(), any(), any());
	}

	@Test
	void createFailsWhenTheDuplicateRowCannotBeFound() {
		when(transactionRows.insertHeader(any(), any(), any(), any(), any(), any(), any())).thenReturn(Optional.empty());
		when(transactionRows.findIdByExternalId("flt-1")).thenReturn(Optional.empty());
		when(metadataValidator.toModel(any(), any())).thenReturn(new FlightMetadata("DUB", "LHR", new BigDecimal("1.00"), List.of()));

		assertThatThrownBy(() -> service.create(request()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("duplicate external_id did not match a stored transaction");
	}

	@Test
	void getReturnsTheTransactionAndRejectsAMissingId() {
		UUID id = UUID.randomUUID();
		Transaction stored = storedTransaction(id);
		when(transactions.findById(id)).thenReturn(Optional.of(stored));
		assertThat(service.get(id).externalId()).isEqualTo("flt-1");

		UUID missing = UUID.randomUUID();
		when(transactions.findById(missing)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.get(missing)).isInstanceOf(TransactionNotFoundException.class);
	}

	@Test
	void listKeepsPageOrderAndAnEmptyPage() {
		assertThat(service.list(50, 0).items()).isEmpty();

		UUID first = UUID.randomUUID();
		UUID second = UUID.randomUUID();
		Transaction firstTransaction = storedTransaction(first);
		Transaction secondTransaction = storedTransaction(second);
		when(transactionRows.count()).thenReturn(2L);
		when(transactionRows.findPage(2, 1)).thenReturn(List.of(first, second));
		when(transactions.findByIdIn(List.of(first, second)))
				.thenReturn(List.of(secondTransaction, firstTransaction));

		var page = service.list(2, 1);
		assertThat(page.total()).isEqualTo(2);
		assertThat(page.limit()).isEqualTo(2);
		assertThat(page.offset()).isEqualTo(1);
		assertThat(page.items()).extracting(TransactionResponse::id).containsExactly(first, second);
	}

	@Test
	void patchReplacesColumnsAndLines() {
		UUID id = UUID.randomUUID();
		ObjectNode body = JsonMapper.builder().build().createObjectNode();
		UpdateTransactionRequest request = new UpdateTransactionRequest(
				"USD",
				Instant.parse("2026-05-01T00:00:00Z"),
				new BigDecimal("12.00"),
				List.of(new TaxLineRequest("VAT", null, new BigDecimal("1.00"))),
				List.of(new FeeLineRequest("YQ", new BigDecimal("2.00"))),
				null,
				true,
				true,
				true,
				true,
				true,
				false);
		Transaction stored = storedTransaction(id);
		when(transactionRows.lockType(id)).thenReturn(Optional.of("flight"));
		when(transactionRows.referencedBySnapshot(id)).thenReturn(false);
		when(patches.parse(body, "flight")).thenReturn(request);
		when(transactions.findById(id)).thenReturn(Optional.of(stored));

		assertThat(service.patch(id, body).id()).isEqualTo(id);

		ArgumentCaptor<TransactionColumnUpdate> update = ArgumentCaptor.forClass(TransactionColumnUpdate.class);
		verify(transactionRows).update(eq(id), update.capture());
		assertThat(update.getValue().currency()).isEqualTo("USD");
		assertThat(update.getValue().currencyPresent()).isTrue();
		assertThat(update.getValue().occurredAtPresent()).isTrue();
		assertThat(update.getValue().totalPresent()).isTrue();
		assertThat(update.getValue().metadataPresent()).isFalse();
		assertThat(update.getValue().touchUpdatedAt()).isTrue();
		verify(transactionRows).deleteTaxLines(id);
		verify(transactionRows).insertTaxLine(id, 0, "VAT", null, new BigDecimal("1.00"));
		verify(transactionRows).deleteFeeLines(id);
		verify(transactionRows).insertFeeLine(id, 0, "YQ", new BigDecimal("2.00"));
	}

	@Test
	void patchStoresMetadataWithoutReplacingLines() {
		UUID id = UUID.randomUUID();
		ObjectNode body = JsonMapper.builder().build().createObjectNode();
		NavanFeeMetadata metadata = new NavanFeeMetadata("trip_fee", "Support", null);
		com.navan.billingservice.model.metadata.NavanFeeMetadata stored =
				new com.navan.billingservice.model.metadata.NavanFeeMetadata("trip_fee", "Support", null);
		when(transactionRows.lockType(id)).thenReturn(Optional.of("navan_fee"));
		when(transactionRows.referencedBySnapshot(id)).thenReturn(false);
		when(patches.parse(body, "navan_fee")).thenReturn(new UpdateTransactionRequest(
				null, null, null, null, null, metadata, false, false, false, false, false, true));
		Transaction storedTransaction = storedTransaction(id);
		when(metadataValidator.toModel("navan_fee", metadata)).thenReturn(stored);
		when(transactions.findById(id)).thenReturn(Optional.of(storedTransaction));

		service.patch(id, body);

		ArgumentCaptor<TransactionColumnUpdate> update = ArgumentCaptor.forClass(TransactionColumnUpdate.class);
		verify(transactionRows).update(eq(id), update.capture());
		assertThat(update.getValue().metadata()).isSameAs(stored);
		assertThat(update.getValue().metadataPresent()).isTrue();
		verify(transactionRows, never()).deleteTaxLines(any());
		verify(transactionRows, never()).deleteFeeLines(any());
	}

	@Test
	void patchOfAnUnchangedBodyDoesNotWrite() {
		UUID id = UUID.randomUUID();
		ObjectNode body = JsonMapper.builder().build().createObjectNode();
		when(transactionRows.lockType(id)).thenReturn(Optional.of("flight"));
		when(transactionRows.referencedBySnapshot(id)).thenReturn(false);
		Transaction stored = storedTransaction(id);
		when(patches.parse(body, "flight")).thenReturn(new UpdateTransactionRequest(
				null, null, null, null, null, null, false, false, false, false, false, false));
		when(transactions.findById(id)).thenReturn(Optional.of(stored));

		service.patch(id, body);

		verify(transactionRows, never()).update(any(), any());
		verify(transactionRows, never()).deleteTaxLines(any());
		verify(transactionRows, never()).deleteFeeLines(any());
	}

	@Test
	void patchRejectsMissingAndBilledTransactions() {
		UUID missing = UUID.randomUUID();
		when(transactionRows.lockType(missing)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.patch(missing, JsonMapper.builder().build().createObjectNode()))
				.isInstanceOf(TransactionNotFoundException.class);

		UUID billed = UUID.randomUUID();
		when(transactionRows.lockType(billed)).thenReturn(Optional.of("flight"));
		when(transactionRows.referencedBySnapshot(billed)).thenReturn(true);
		assertThatThrownBy(() -> service.patch(billed, JsonMapper.builder().build().createObjectNode()))
				.isInstanceOf(BilledTransactionException.class);
		verify(patches, never()).parse(any(), any());
	}

	@Test
	void deleteRemovesAnUnbilledTransaction() {
		UUID id = UUID.randomUUID();
		when(transactionRows.lockType(id)).thenReturn(Optional.of("flight"));
		when(transactionRows.referencedBySnapshot(id)).thenReturn(false);

		service.delete(id);

		verify(transactionRows).delete(id);
	}

	@Test
	void deleteRejectsMissingAndBilledTransactions() {
		UUID missing = UUID.randomUUID();
		when(transactionRows.lockType(missing)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.delete(missing)).isInstanceOf(TransactionNotFoundException.class);

		UUID billed = UUID.randomUUID();
		when(transactionRows.lockType(billed)).thenReturn(Optional.of("flight"));
		when(transactionRows.referencedBySnapshot(billed)).thenReturn(true);
		assertThatThrownBy(() -> service.delete(billed)).isInstanceOf(BilledTransactionException.class);
		verify(transactionRows, never()).delete(any());
	}

	private CreateTransactionRequest request() {
		return new CreateTransactionRequest(
				"flight",
				"flt-1",
				"EUR",
				OCCURRED_AT,
				new BigDecimal("10.00"),
				List.of(),
				List.of(),
				new NavanFeeMetadata("trip_fee", "Support", null));
	}

	private Transaction storedTransaction(UUID id) {
		Transaction transaction = mock(Transaction.class);
		when(transaction.getId()).thenReturn(id);
		when(transaction.getType()).thenReturn("rail");
		when(transaction.getExternalId()).thenReturn("flt-1");
		when(transaction.getCurrency()).thenReturn(" eur ");
		when(transaction.getOccurredAt()).thenReturn(OCCURRED_AT);
		when(transaction.getTotal()).thenReturn(new BigDecimal("10.0000"));
		when(transaction.getTaxLines()).thenReturn(List.of());
		when(transaction.getFeeLines()).thenReturn(List.of());
		when(transaction.getMetadata()).thenReturn(null);
		when(transaction.getCreatedAt()).thenReturn(OCCURRED_AT);
		when(transaction.getUpdatedAt()).thenReturn(OCCURRED_AT);
		return transaction;
	}

}
