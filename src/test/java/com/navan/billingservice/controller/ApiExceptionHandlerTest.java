package com.navan.billingservice.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.navan.billingservice.exception.BilledTransactionException;
import com.navan.billingservice.exception.DuplicateExternalIdException;
import com.navan.billingservice.exception.InvalidInvoiceException;
import com.navan.billingservice.exception.InvalidPageException;
import com.navan.billingservice.exception.InvalidTransactionException;
import com.navan.billingservice.exception.InvoiceConflictException;
import com.navan.billingservice.exception.InvoiceNotFoundException;
import com.navan.billingservice.exception.TransactionNotFoundException;

class ApiExceptionHandlerTest {

	private final ApiExceptionHandler handler = new ApiExceptionHandler();

	@Test
	void mapsInvalidRequestsToBadRequest() {
		assertThat(handler.invalid(new InvalidTransactionException("amount is required")).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(handler.invalidInvoice(new InvalidInvoiceException("invoice needs a transaction")).getBody().error())
				.isEqualTo("invalid_request");
		assertThat(handler.invalidBody(mock(MethodArgumentNotValidException.class)).getBody().error())
				.isEqualTo("invalid_request");
		assertThat(handler.unreadable(mock(HttpMessageNotReadableException.class)).getBody().existingId()).isNull();
		assertThat(handler.invalidPage(new InvalidPageException()).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(handler.invalidPage(mock(MethodArgumentTypeMismatchException.class)).getBody().error())
				.isEqualTo("invalid_request");
	}

	@Test
	void mapsConflictsAndMissingResources() {
		UUID existingId = UUID.randomUUID();
		var duplicate = handler.duplicate(new DuplicateExternalIdException(existingId));
		assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(duplicate.getBody().error()).isEqualTo("duplicate_external_id");
		assertThat(duplicate.getBody().existingId()).isEqualTo(existingId);

		var billed = handler.billed(new BilledTransactionException());
		assertThat(billed.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(billed.getBody().error()).isEqualTo("billed_transaction");

		var mixed = handler.invoiceConflict(new InvoiceConflictException("mixed_currency"));
		assertThat(mixed.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(mixed.getBody().error()).isEqualTo("mixed_currency");

		assertThat(handler.missing(new TransactionNotFoundException()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(handler.missingInvoice(new InvoiceNotFoundException()).getBody().error()).isEqualTo("not_found");
	}

}
