package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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

	public static InvoiceResponse from(Invoice invoice) {
		List<InvoiceTransactionSnapshot> snapshots = invoice.getSnapshots();
		return new InvoiceResponse(
				invoice.getId(),
				invoice.getCurrency().trim(),
				money(invoice.getTotal()),
				snapshots.stream().map(InvoiceResponse::snapshot).toList(),
				taxRollups(snapshots),
				feeRollups(snapshots),
				invoice.getCreatedAt(),
				invoice.getUpdatedAt());
	}

	private static InvoiceTransactionResponse snapshot(InvoiceTransactionSnapshot snapshot) {
		return new InvoiceTransactionResponse(
				snapshot.getTransactionId(),
				snapshot.getPosition(),
				snapshot.getType(),
				money(snapshot.getTotal()),
				snapshot.getTaxLines().stream().map(InvoiceResponse::taxLine).toList(),
				snapshot.getFeeLines().stream().map(InvoiceResponse::feeLine).toList(),
				snapshot.getMetadata());
	}

	private static TaxLineResponse taxLine(InvoiceTaxLine line) {
		return TaxLineResponse.of(line.getName(), line.getRate(), line.getAmount());
	}

	private static FeeLineResponse feeLine(InvoiceFeeLine line) {
		return FeeLineResponse.of(line.getName(), line.getAmount());
	}

	private static List<TaxLineResponse> taxRollups(List<InvoiceTransactionSnapshot> snapshots) {
		Map<TaxGroup, BigDecimal> sums = new LinkedHashMap<>();
		for (InvoiceTransactionSnapshot snapshot : snapshots) {
			for (InvoiceTaxLine line : snapshot.getTaxLines()) {
				sums.merge(new TaxGroup(line.getName(), rateKey(line.getRate())), line.getAmount(), BigDecimal::add);
			}
		}
		List<TaxLineResponse> rollups = new ArrayList<>();
		sums.forEach((group, amount) -> rollups.add(TaxLineResponse.of(group.name(), group.rate(), amount)));
		return List.copyOf(rollups);
	}

	private static List<FeeLineResponse> feeRollups(List<InvoiceTransactionSnapshot> snapshots) {
		Map<String, BigDecimal> sums = new LinkedHashMap<>();
		for (InvoiceTransactionSnapshot snapshot : snapshots) {
			for (InvoiceFeeLine line : snapshot.getFeeLines()) {
				sums.merge(line.getName(), line.getAmount(), BigDecimal::add);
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

	private static BigDecimal money(BigDecimal value) {
		return value.setScale(2, RoundingMode.HALF_UP);
	}

	private record TaxGroup(String name, BigDecimal rate) {
	}

}
