package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.navan.billingservice.dto.metadata.TransactionMetadata;
import com.navan.billingservice.model.Invoice;
import com.navan.billingservice.model.InvoiceFeeLine;
import com.navan.billingservice.model.InvoiceTaxLine;
import com.navan.billingservice.model.InvoiceTransactionSnapshot;

public record InvoiceResponse(
		UUID id,
		String currency,
		BigDecimal total,
		List<InvoiceTransactionResponse> transactions,
		List<TaxLineResponse> taxRollups,
		List<FeeLineResponse> feeRollups,
		Instant createdAt,
		Instant updatedAt) {

	public static InvoiceResponse from(Invoice invoice, Map<UUID, TransactionMetadata> metadata) {
		Map<UUID, List<TaxLineResponse>> taxLines = new LinkedHashMap<>();
		Map<UUID, List<FeeLineResponse>> feeLines = new LinkedHashMap<>();
		for (InvoiceTransactionSnapshot snapshot : invoice.getSnapshots()) {
			taxLines.put(snapshot.getId(), snapshot.getTaxLines().stream().map(InvoiceResponse::taxLine).toList());
			feeLines.put(snapshot.getId(), snapshot.getFeeLines().stream().map(InvoiceResponse::feeLine).toList());
		}
		return from(invoice, taxLines, feeLines, metadata);
	}

	public static InvoiceResponse from(
			Invoice invoice,
			Map<UUID, List<TaxLineResponse>> taxLines,
			Map<UUID, List<FeeLineResponse>> feeLines,
			Map<UUID, TransactionMetadata> metadata) {
		List<InvoiceTransactionResponse> transactions = invoice.getSnapshots().stream()
				.map(snapshot -> snapshot(snapshot, taxLines, feeLines, metadata))
				.toList();
		return new InvoiceResponse(
				invoice.getId(),
				ScaledMoney.currency(invoice.getCurrency()),
				ScaledMoney.amount(invoice.getTotal()),
				transactions,
				taxRollups(transactions),
				feeRollups(transactions),
				invoice.getCreatedAt(),
				invoice.getUpdatedAt());
	}

	private static InvoiceTransactionResponse snapshot(
			InvoiceTransactionSnapshot snapshot,
			Map<UUID, List<TaxLineResponse>> taxLines,
			Map<UUID, List<FeeLineResponse>> feeLines,
			Map<UUID, TransactionMetadata> metadata) {
		return new InvoiceTransactionResponse(
				snapshot.getTransactionId(),
				snapshot.getPosition(),
				snapshot.getType(),
				ScaledMoney.amount(snapshot.getTotal()),
				taxLines.getOrDefault(snapshot.getId(), List.of()),
				feeLines.getOrDefault(snapshot.getId(), List.of()),
				metadata.get(snapshot.getId()));
	}

	private static TaxLineResponse taxLine(InvoiceTaxLine line) {
		return TaxLineResponse.of(line.getName(), line.getRate(), line.getAmount());
	}

	private static FeeLineResponse feeLine(InvoiceFeeLine line) {
		return FeeLineResponse.of(line.getName(), line.getAmount());
	}

	private static List<TaxLineResponse> taxRollups(List<InvoiceTransactionResponse> transactions) {
		Map<TaxGroup, BigDecimal> sums = new LinkedHashMap<>();
		for (InvoiceTransactionResponse transaction : transactions) {
			for (TaxLineResponse line : transaction.taxLines()) {
				sums.merge(new TaxGroup(line.name(), rateKey(line.rate())), line.amount(), BigDecimal::add);
			}
		}
		List<TaxLineResponse> rollups = new ArrayList<>();
		sums.forEach((group, amount) -> rollups.add(TaxLineResponse.of(group.name(), group.rate(), amount)));
		return List.copyOf(rollups);
	}

	private static List<FeeLineResponse> feeRollups(List<InvoiceTransactionResponse> transactions) {
		Map<String, BigDecimal> sums = new LinkedHashMap<>();
		for (InvoiceTransactionResponse transaction : transactions) {
			for (FeeLineResponse line : transaction.feeLines()) {
				sums.merge(line.name(), line.amount(), BigDecimal::add);
			}
		}
		List<FeeLineResponse> rollups = new ArrayList<>();
		sums.forEach((name, amount) -> rollups.add(FeeLineResponse.of(name, amount)));
		return List.copyOf(rollups);
	}

	private static BigDecimal rateKey(BigDecimal rate) {
		if (rate == null) {
			return null;
		}
		BigDecimal stripped = rate.stripTrailingZeros();
		return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
	}

	private record TaxGroup(String name, BigDecimal rate) {
	}

}
