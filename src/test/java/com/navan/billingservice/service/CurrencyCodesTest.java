package com.navan.billingservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.navan.billingservice.exception.InvalidTransactionException;

class CurrencyCodesTest {

	@Test
	void requireUppercasesAThreeLetterCode() {
		assertThat(CurrencyCodes.require("eur")).isEqualTo("EUR");
	}

	@Test
	void requireRejectsMissingOrMalformedCodes() {
		assertThatThrownBy(() -> CurrencyCodes.require(null))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("currency is required");
		assertThatThrownBy(() -> CurrencyCodes.require("US"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("currency is required");
		assertThatThrownBy(() -> CurrencyCodes.require("US1"))
				.isInstanceOf(InvalidTransactionException.class)
				.hasMessage("currency is required");
	}

	@Test
	void responseTrimsAndUppercases() {
		assertThat(CurrencyCodes.response(" eur ")).isEqualTo("EUR");
	}

}
