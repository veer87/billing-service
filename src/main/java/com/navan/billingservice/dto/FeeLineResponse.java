package com.navan.billingservice.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;

import com.navan.billingservice.model.TransactionFeeLine;

public record FeeLineResponse(String name, BigDecimal amount) {

	static FeeLineResponse from(TransactionFeeLine line) {
		return new FeeLineResponse(line.getName(), line.getAmount().setScale(2, RoundingMode.HALF_UP));
	}

}
