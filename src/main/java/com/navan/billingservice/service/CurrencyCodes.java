package com.navan.billingservice.service;

import java.util.Locale;
import java.util.regex.Pattern;

import com.navan.billingservice.exception.InvalidTransactionException;

public final class CurrencyCodes {

	private static final Pattern LETTERS = Pattern.compile("[A-Za-z]{3}");

	private CurrencyCodes() {
	}

	public static String require(String value) {
		if (value == null || !LETTERS.matcher(value).matches()) {
			throw new InvalidTransactionException("currency is required");
		}
		return value.toUpperCase(Locale.ROOT);
	}

	public static String response(String value) {
		return value.trim().toUpperCase(Locale.ROOT);
	}

}
