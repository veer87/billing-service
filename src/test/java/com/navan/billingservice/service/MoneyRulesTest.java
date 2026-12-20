package com.navan.billingservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.navan.billingservice.exception.InvalidTransactionException;

class MoneyRulesTest {

	@Test
	void moneyScalesToTwoDecimalPlaces() {
		assertThat(MoneyRules.money(new BigDecimal("10"))).isEqualTo(new BigDecimal("10.00"));
		assertThat(MoneyRules.money(new BigDecimal("10.50"))).isEqualTo(new BigDecimal("10.50"));
	}

	@Test
	void moneyRejectsMissingAndOverlyPreciseAmounts() {
		assertThatThrownBy(() -> MoneyRules.money(null))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("amount is required");
		assertThatThrownBy(() -> MoneyRules.money(new BigDecimal("10.555")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("amount must have at most 2 decimal places");
	}

	@Test
	void rateAllowsNullAndUpToSixDecimalPlaces() {
		assertThat(MoneyRules.rate(null)).isNull();
		BigDecimal rate = new BigDecimal("0.123456");
		assertThat(MoneyRules.rate(rate)).isEqualTo(rate);
	}

	@Test
	void rateRejectsMoreThanSixDecimalPlaces() {
		assertThatThrownBy(() -> MoneyRules.rate(new BigDecimal("0.1234567")))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("rate must have at most 6 decimal places");
	}

}
