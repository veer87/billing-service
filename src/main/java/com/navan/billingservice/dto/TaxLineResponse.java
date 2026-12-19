package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.navan.billingservice.model.TransactionTaxLine;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TaxLineResponse(String name, BigDecimal rate, BigDecimal amount) {

	static TaxLineResponse from(TransactionTaxLine line) {
		return of(line.getName(), line.getRate(), line.getAmount());
	}

	static TaxLineResponse of(String name, BigDecimal rate, BigDecimal amount) {
		return new TaxLineResponse(name, rate(rate), money(amount));
	}

	private static BigDecimal money(BigDecimal value) {
		return value.setScale(2, RoundingMode.HALF_UP);
	}

	private static BigDecimal rate(BigDecimal value) {
		if (value == null) {
			return null;
		}
		BigDecimal stripped = value.stripTrailingZeros();
		return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
	}

}
