package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;

import com.navan.billingservice.model.TransactionFeeLine;

public record FeeLineResponse(String name, BigDecimal amount) {

	static FeeLineResponse from(TransactionFeeLine line) {
		return of(line.getName(), line.getAmount());
	}

	static FeeLineResponse of(String name, BigDecimal amount) {
		return new FeeLineResponse(name, amount.setScale(2, RoundingMode.HALF_UP));
	}

}
