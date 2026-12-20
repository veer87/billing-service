package com.navan.billingservice.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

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

	@Test
	void remembersTheErrorCodeAndDoesNotLogExpectedClientErrors() {
		ListAppender<ILoggingEvent> events = attachLog();
		MockHttpServletRequest request = new MockHttpServletRequest();
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
		try {
			UUID existingId = UUID.randomUUID();
			handler.duplicate(new DuplicateExternalIdException(existingId));
			assertThat(request.getAttribute(RequestCorrelationFilter.ERROR_CODE)).isEqualTo("duplicate_external_id");
			var missing = handler.unexpected(new NoResourceFoundException(HttpMethod.GET, "/missing", "missing"));
			var method = handler.unexpected(new HttpRequestMethodNotSupportedException("TRACE"));

			assertThat(request.getAttribute(RequestCorrelationFilter.ERROR_CODE)).isEqualTo("invalid_request");
			assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
			assertThat(missing.getBody().error()).isEqualTo("not_found");
			assertThat(method.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
			assertThat(method.getBody().error()).isEqualTo("invalid_request");
			assertThat(events.list).isEmpty();
		}
		finally {
			RequestContextHolder.resetRequestAttributes();
			detachLog(events);
		}
	}

	@Test
	void logsAnUnexpectedFailureOnceWithoutReturningItsMessage() {
		ListAppender<ILoggingEvent> events = attachLog();
		MockHttpServletRequest request = new MockHttpServletRequest();
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
		MDC.put(RequestCorrelationFilter.REQUEST_ID, "req-500");
		try {
			var response = handler.unexpected(new IllegalStateException("database password"));

			assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
			assertThat(response.getBody().error()).isEqualTo("internal_error");
			assertThat(response.getBody().existingId()).isNull();
			assertThat(response.getBody().toString()).doesNotContain("database password");
			assertThat(request.getAttribute(RequestCorrelationFilter.FAILURE_LOGGED)).isEqualTo(true);
			assertThat(events.list).hasSize(1);
			ILoggingEvent event = events.list.getFirst();
			assertThat(event.getLevel()).isEqualTo(Level.ERROR);
			assertThat(event.getFormattedMessage()).contains("requestId=req-500");
			assertThat(event.getFormattedMessage()).contains("error=internal_error");
			assertThat(event.getFormattedMessage()).doesNotContain("database password");
			assertThat(event.getThrowableProxy().getMessage()).isEqualTo("database password");
		}
		finally {
			MDC.clear();
			RequestContextHolder.resetRequestAttributes();
			detachLog(events);
		}
	}

	private ListAppender<ILoggingEvent> attachLog() {
		Logger logger = (Logger) org.slf4j.LoggerFactory.getLogger(ApiExceptionHandler.class);
		ListAppender<ILoggingEvent> events = new ListAppender<>();
		events.start();
		logger.addAppender(events);
		return events;
	}

	private void detachLog(ListAppender<ILoggingEvent> events) {
		Logger logger = (Logger) org.slf4j.LoggerFactory.getLogger(ApiExceptionHandler.class);
		logger.detachAppender(events);
	}

}
