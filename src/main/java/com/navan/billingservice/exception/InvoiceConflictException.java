package com.navan.billingservice.exception;

public class InvoiceConflictException extends RuntimeException {

	private final String error;

	public InvoiceConflictException(String error) {
		this.error = error;
	}

	public String error() {
		return error;
	}

}
