package com.navan.billingservice.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

import com.navan.billingservice.exception.InvalidTransactionException;

public final class MoneyRules {

	private MoneyRules() {
	}

	public static BigDecimal money(BigDecimal value) {
		if (value == null) {
			throw new InvalidTransactionException("amount is required");
		}
		if (value.stripTrailingZeros().scale() > 2) {
			throw new InvalidTransactionException("amount must have at most 2 decimal places");
		}
		return value.setScale(2, RoundingMode.UNNECESSARY);
	}

	public static BigDecimal rate(BigDecimal value) {
		if (value == null) {
			return null;
		}
		if (value.stripTrailingZeros().scale() > 6) {
			throw new InvalidTransactionException("rate must have at most 6 decimal places");
		}
		return value;
	}

}
