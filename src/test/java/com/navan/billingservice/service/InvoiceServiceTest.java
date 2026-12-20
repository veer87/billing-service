package com.navan.billingservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.navan.billingservice.dto.CreateInvoiceRequest;
import com.navan.billingservice.dto.InvoiceResponse;
import com.navan.billingservice.dto.MetadataDocuments;
import com.navan.billingservice.dto.TaxLineResponse;
import com.navan.billingservice.dto.metadata.NavanFeeMetadata;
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

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class InvoiceServiceTest {

	private static final Instant NOW = Instant.parse("2026-03-01T08:30:00Z");

	private final InvoiceJdbcRepository invoiceRows = mock(InvoiceJdbcRepository.class);

	private final InvoiceRepository invoices = mock(InvoiceRepository.class);

	private final MetadataDocuments metadataDocuments = mock(MetadataDocuments.class);

	private final InvoiceService service = new InvoiceService(invoiceRows, invoices, metadataDocuments);

	@Test
	void createFromOneTransactionCopiesASnapshot() {
		UUID transactionId = UUID.randomUUID();
		UUID invoiceId = UUID.randomUUID();
		UUID snapshotId = UUID.randomUUID();
		ObjectNode metadata = JsonMapper.builder().build().createObjectNode();
		when(invoiceRows.lockAll(List.of(transactionId))).thenReturn(List.of(locked(transactionId, "EUR", "10.00", metadata)));
		when(invoiceRows.insertInvoice(eq("EUR"), eq(new BigDecimal("10.00")), any())).thenReturn(invoiceId);
		Invoice invoice = storedInvoice(invoiceId, "10.0000");
		when(invoiceRows.insertSnapshot(eq(invoiceId), eq(transactionId), eq(0), eq("flight"), eq(new BigDecimal("10.00")), eq(metadata)))
				.thenReturn(snapshotId);
		when(invoices.findById(invoiceId)).thenReturn(Optional.of(invoice));

		InvoiceResponse created = service.create(new CreateInvoiceRequest(transactionId, null));

		assertThat(created.id()).isEqualTo(invoiceId);
		assertThat(created.currency()).isEqualTo("EUR");
		assertThat(created.total()).isEqualByComparingTo("10.00");
		verify(invoiceRows).copyTaxLines(snapshotId, transactionId);
		verify(invoiceRows).copyFeeLines(snapshotId, transactionId);
	}

	@Test
	void createFromSeveralTransactionsSumsOneCurrency() {
		UUID first = UUID.randomUUID();
		UUID second = UUID.randomUUID();
		UUID invoiceId = UUID.randomUUID();
		ObjectNode metadata = JsonMapper.builder().build().createObjectNode();
		when(invoiceRows.lockAll(any())).thenReturn(List.of(
				locked(first, "EUR", "10.00", metadata),
				locked(second, "EUR", "20.00", metadata)));
		when(invoiceRows.insertInvoice(eq("EUR"), eq(new BigDecimal("30.00")), any())).thenReturn(invoiceId);
		Invoice invoice = storedInvoice(invoiceId, "30.0000");
		when(invoiceRows.insertSnapshot(any(), any(), anyInt(), any(), any(), any())).thenReturn(UUID.randomUUID());
		when(invoices.findById(invoiceId)).thenReturn(Optional.of(invoice));

		InvoiceResponse created = service.create(new CreateInvoiceRequest(null, ids(first, second)));

		assertThat(created.total()).isEqualByComparingTo("30.00");
		verify(invoiceRows, times(2)).copyTaxLines(any(), any());
		verify(invoiceRows, times(2)).copyFeeLines(any(), any());
	}

	@Test
	void createRejectsInvalidMembersDuplicatesMixedCurrencyAndMissingRows() {
		UUID id = UUID.randomUUID();
		assertThatThrownBy(() -> service.create(new CreateInvoiceRequest(id, ids(id))))
				.isInstanceOf(InvalidInvoiceException.class)
				.hasMessage("send transaction_id or transaction_ids");
		assertThatThrownBy(() -> service.create(new CreateInvoiceRequest(null, null)))
				.isInstanceOf(InvalidInvoiceException.class)
				.hasMessage("invoice needs a transaction");
		assertThatThrownBy(() -> service.create(new CreateInvoiceRequest(null, List.of())))
				.isInstanceOf(InvalidInvoiceException.class)
				.hasMessage("invoice needs a transaction");
		assertThatThrownBy(() -> service.create(new CreateInvoiceRequest(null, Arrays.asList((UUID) null))))
				.isInstanceOf(InvalidInvoiceException.class)
				.hasMessage("transaction id is required");
		assertThatThrownBy(() -> service.create(new CreateInvoiceRequest(null, ids(id, id))))
				.isInstanceOf(InvoiceConflictException.class)
				.extracting(ex -> ((InvoiceConflictException) ex).error())
				.isEqualTo("duplicate_transaction_id");

		UUID other = UUID.randomUUID();
		ObjectNode metadata = JsonMapper.builder().build().createObjectNode();
		when(invoiceRows.lockAll(any())).thenReturn(List.of(
				locked(id, "EUR", "10.00", metadata),
				locked(other, "USD", "10.00", metadata)));
		assertThatThrownBy(() -> service.create(new CreateInvoiceRequest(null, ids(id, other))))
				.isInstanceOf(InvoiceConflictException.class)
				.extracting(ex -> ((InvoiceConflictException) ex).error())
				.isEqualTo("mixed_currency");

		when(invoiceRows.lockAll(any())).thenReturn(List.of(locked(id, "EUR", "10.00", metadata)));
		assertThatThrownBy(() -> service.create(new CreateInvoiceRequest(null, ids(id, other))))
				.isInstanceOf(TransactionNotFoundException.class);
		verify(invoiceRows, never()).insertInvoice(any(), any(), any());
	}

	@Test
	void getRejectsAMissingInvoice() {
		UUID id = UUID.randomUUID();
		when(invoices.findById(id)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.get(id)).isInstanceOf(InvoiceNotFoundException.class);
	}

	@Test
	void listReturnsAnEmptyPageAndRollsUpSnapshotLines() {
		assertThat(service.list(50, 0).items()).isEmpty();

		UUID invoiceId = UUID.randomUUID();
		UUID snapshotId = UUID.randomUUID();
		UUID transactionId = UUID.randomUUID();
		ObjectNode metadataNode = JsonMapper.builder().build().createObjectNode();
		NavanFeeMetadata metadata = new NavanFeeMetadata("trip_fee", "Support", null);
		Invoice invoice = storedInvoice(invoiceId, "15.0000");
		InvoiceTransactionSnapshot snapshot = mock(InvoiceTransactionSnapshot.class);
		when(snapshot.getId()).thenReturn(snapshotId);
		when(snapshot.getTransactionId()).thenReturn(transactionId);
		when(snapshot.getPosition()).thenReturn(0);
		when(snapshot.getType()).thenReturn("navan_fee");
		when(snapshot.getTotal()).thenReturn(new BigDecimal("15.0000"));
		when(snapshot.getMetadata()).thenReturn(metadataNode);
		when(invoice.getSnapshots()).thenReturn(List.of(snapshot));
		when(invoiceRows.count()).thenReturn(1L);
		when(invoiceRows.findPage(1, 0)).thenReturn(List.of(invoiceId));
		when(invoices.findByIdIn(List.of(invoiceId))).thenReturn(List.of(invoice));
		when(invoiceRows.findTaxLines(List.of(snapshotId))).thenReturn(List.of(
				new SnapshotTaxLineRow(snapshotId, 0, "VAT", new BigDecimal("0.200000"), new BigDecimal("1.5000")),
				new SnapshotTaxLineRow(snapshotId, 1, "VAT", new BigDecimal("0.20"), new BigDecimal("0.5000")),
				new SnapshotTaxLineRow(snapshotId, 2, "VAT", null, new BigDecimal("4.0000"))));
		when(invoiceRows.findFeeLines(List.of(snapshotId))).thenReturn(List.of(
				new SnapshotFeeLineRow(snapshotId, 0, "YQ", new BigDecimal("1.0000")),
				new SnapshotFeeLineRow(snapshotId, 1, "YQ", new BigDecimal("2.0000"))));
		when(metadataDocuments.read("navan_fee", metadataNode)).thenReturn(metadata);

		var page = service.list(1, 0);

		assertThat(page.total()).isEqualTo(1);
		assertThat(page.limit()).isEqualTo(1);
		assertThat(page.offset()).isZero();
		InvoiceResponse item = page.items().get(0);
		assertThat(item.transactions()).singleElement().satisfies(transaction -> {
			assertThat(transaction.transactionId()).isEqualTo(transactionId);
			assertThat(transaction.metadata()).isSameAs(metadata);
		});
		assertThat(item.taxRollups()).containsExactly(
				TaxLineResponse.of("VAT", new BigDecimal("0.20"), new BigDecimal("2.00")),
				TaxLineResponse.of("VAT", null, new BigDecimal("4.00")));
		assertThat(item.feeRollups()).singleElement().satisfies(fee -> {
			assertThat(fee.name()).isEqualTo("YQ");
			assertThat(fee.amount()).isEqualByComparingTo("3.00");
		});
	}

	@Test
	void replaceRebuildsSnapshotsAndRejectsAMissingInvoice() {
		UUID invoiceId = UUID.randomUUID();
		UUID transactionId = UUID.randomUUID();
		ObjectNode metadata = JsonMapper.builder().build().createObjectNode();
		when(invoiceRows.lockInvoice(invoiceId)).thenReturn(false);
		assertThatThrownBy(() -> service.replace(invoiceId, new CreateInvoiceRequest(transactionId, null)))
				.isInstanceOf(InvoiceNotFoundException.class);

		when(invoiceRows.lockInvoice(invoiceId)).thenReturn(true);
		when(invoiceRows.lockAll(List.of(transactionId))).thenReturn(List.of(locked(transactionId, "EUR", "10.00", metadata)));
		Invoice invoice = storedInvoice(invoiceId, "10.0000");
		when(invoiceRows.insertSnapshot(any(), any(), anyInt(), any(), any(), any())).thenReturn(UUID.randomUUID());
		when(invoices.findFreshById(invoiceId)).thenReturn(Optional.of(invoice));

		InvoiceResponse replaced = service.replace(invoiceId, new CreateInvoiceRequest(transactionId, null));

		assertThat(replaced.id()).isEqualTo(invoiceId);
		verify(invoiceRows).deleteSnapshots(invoiceId);
		verify(invoiceRows).updateHeader(eq(invoiceId), eq("EUR"), eq(new BigDecimal("10.00")), any());
	}

	@Test
	void replaceFailsWhenTheFreshReadMissesTheInvoice() {
		UUID invoiceId = UUID.randomUUID();
		UUID transactionId = UUID.randomUUID();
		ObjectNode metadata = JsonMapper.builder().build().createObjectNode();
		when(invoiceRows.lockInvoice(invoiceId)).thenReturn(true);
		when(invoiceRows.lockAll(List.of(transactionId))).thenReturn(List.of(locked(transactionId, "EUR", "10.00", metadata)));
		when(invoiceRows.insertSnapshot(any(), any(), anyInt(), any(), any(), any())).thenReturn(UUID.randomUUID());
		when(invoices.findFreshById(invoiceId)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.replace(invoiceId, new CreateInvoiceRequest(transactionId, null)))
				.isInstanceOf(InvoiceNotFoundException.class);
	}

	@Test
	void deleteRemovesALockedInvoiceAndRejectsAMissingOne() {
		UUID missing = UUID.randomUUID();
		when(invoiceRows.lockInvoice(missing)).thenReturn(false);
		assertThatThrownBy(() -> service.delete(missing)).isInstanceOf(InvoiceNotFoundException.class);

		UUID id = UUID.randomUUID();
		when(invoiceRows.lockInvoice(id)).thenReturn(true);
		service.delete(id);
		verify(invoiceRows).deleteInvoice(id);
		verify(invoiceRows, never()).deleteInvoice(missing);
	}

	private static List<UUID> ids(UUID... values) {
		return new ArrayList<>(Arrays.asList(values));
	}

	private LockedTransaction locked(UUID id, String currency, String total, ObjectNode metadata) {
		return new LockedTransaction(id, "flight", currency, new BigDecimal(total), metadata);
	}

	private Invoice storedInvoice(UUID id, String total) {
		Invoice invoice = mock(Invoice.class);
		when(invoice.getId()).thenReturn(id);
		when(invoice.getCurrency()).thenReturn("eur");
		when(invoice.getTotal()).thenReturn(new BigDecimal(total));
		when(invoice.getCreatedAt()).thenReturn(NOW);
		when(invoice.getUpdatedAt()).thenReturn(NOW);
		when(invoice.getSnapshots()).thenReturn(List.of());
		return invoice;
	}

}
