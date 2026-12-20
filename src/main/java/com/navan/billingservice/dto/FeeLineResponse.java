package com.navan.billingservice.dto;

import java.math.BigDecimal;

import com.navan.billingservice.model.TransactionFeeLine;

public record FeeLineResponse(String name, BigDecimal amount) {

	static FeeLineResponse from(TransactionFeeLine line) {
		return of(line.getName(), line.getAmount());
	}

	public static FeeLineResponse of(String name, BigDecimal amount) {
		return new FeeLineResponse(name, ScaledMoney.amount(amount));
	}

}
