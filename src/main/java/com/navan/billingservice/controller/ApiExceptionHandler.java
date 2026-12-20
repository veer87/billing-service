package com.navan.billingservice.controller;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.navan.billingservice.dto.ApiError;
import com.navan.billingservice.exception.BilledTransactionException;
import com.navan.billingservice.exception.DuplicateExternalIdException;
import com.navan.billingservice.exception.InvalidInvoiceException;
import com.navan.billingservice.exception.InvalidPageException;
import com.navan.billingservice.exception.InvalidTransactionException;
import com.navan.billingservice.exception.InvoiceConflictException;
import com.navan.billingservice.exception.InvoiceNotFoundException;
import com.navan.billingservice.exception.TransactionNotFoundException;

@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler(InvalidTransactionException.class)
	ResponseEntity<ApiError> invalid(InvalidTransactionException ex) {
		return error(HttpStatus.BAD_REQUEST, "invalid_request", null);
	}

	@ExceptionHandler(InvalidInvoiceException.class)
	ResponseEntity<ApiError> invalidInvoice(InvalidInvoiceException ex) {
		return error(HttpStatus.BAD_REQUEST, "invalid_request", null);
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ApiError> invalidBody(MethodArgumentNotValidException ex) {
		return error(HttpStatus.BAD_REQUEST, "invalid_request", null);
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException ex) {
		return error(HttpStatus.BAD_REQUEST, "invalid_request", null);
	}

	@ExceptionHandler({ InvalidPageException.class, MethodArgumentTypeMismatchException.class })
	ResponseEntity<ApiError> invalidPage(Exception ex) {
		return error(HttpStatus.BAD_REQUEST, "invalid_request", null);
	}

	@ExceptionHandler(BilledTransactionException.class)
	ResponseEntity<ApiError> billed(BilledTransactionException ex) {
		return error(HttpStatus.CONFLICT, "billed_transaction", null);
	}

	@ExceptionHandler(TransactionNotFoundException.class)
	ResponseEntity<ApiError> missing(TransactionNotFoundException ex) {
		return error(HttpStatus.NOT_FOUND, "not_found", null);
	}

	@ExceptionHandler(InvoiceNotFoundException.class)
	ResponseEntity<ApiError> missingInvoice(InvoiceNotFoundException ex) {
		return error(HttpStatus.NOT_FOUND, "not_found", null);
	}

	@ExceptionHandler(InvoiceConflictException.class)
	ResponseEntity<ApiError> invoiceConflict(InvoiceConflictException ex) {
		return error(HttpStatus.CONFLICT, ex.error(), null);
	}

	@ExceptionHandler(DuplicateExternalIdException.class)
	ResponseEntity<ApiError> duplicate(DuplicateExternalIdException ex) {
		return error(HttpStatus.CONFLICT, "duplicate_external_id", ex.existingId());
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ApiError> unexpected(Exception ex) {
		if (ex instanceof ErrorResponse response && response.getStatusCode().is4xxClientError()) {
			return error(response.getStatusCode(), clientErrorCode(response.getStatusCode()), null);
		}
		mark(RequestCorrelationFilter.FAILURE_LOGGED, Boolean.TRUE);
		log.error(
				"requestId={} operation={} status=500 error=internal_error",
				MDC.get(RequestCorrelationFilter.REQUEST_ID),
				MDC.get(RequestCorrelationFilter.OPERATION),
				ex);
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(new ApiError("internal_error", null));
	}

	private static ResponseEntity<ApiError> error(HttpStatusCode status, String code, UUID existingId) {
		mark(RequestCorrelationFilter.ERROR_CODE, code);
		return ResponseEntity.status(status).body(new ApiError(code, existingId));
	}

	private static String clientErrorCode(HttpStatusCode status) {
		if (status.value() == HttpStatus.NOT_FOUND.value()) {
			return "not_found";
		}
		return "invalid_request";
	}

	private static void mark(String name, Object value) {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (attributes != null) {
			attributes.setAttribute(name, value, RequestAttributes.SCOPE_REQUEST);
		}
	}

}
