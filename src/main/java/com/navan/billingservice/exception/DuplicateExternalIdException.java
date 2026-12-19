package com.navan.billingservice.exception;

import java.util.UUID;

public class DuplicateExternalIdException extends RuntimeException {

	private final UUID existingId;

	public DuplicateExternalIdException(UUID existingId) {
		this.existingId = existingId;
	}

	public UUID existingId() {
		return existingId;
	}

}
