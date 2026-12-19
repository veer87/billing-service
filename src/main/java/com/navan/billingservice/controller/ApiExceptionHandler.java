package com.navan.billingservice.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.navan.billingservice.dto.ApiError;
import com.navan.billingservice.exception.DuplicateExternalIdException;
import com.navan.billingservice.exception.InvalidTransactionException;
import com.navan.billingservice.exception.TransactionNotFoundException;

@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler(InvalidTransactionException.class)
	ResponseEntity<ApiError> invalid(InvalidTransactionException ex) {
		return ResponseEntity.badRequest().body(new ApiError("invalid_request", null));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ApiError> invalidBody(MethodArgumentNotValidException ex) {
		return ResponseEntity.badRequest().body(new ApiError("invalid_request", null));
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException ex) {
		return ResponseEntity.badRequest().body(new ApiError("invalid_request", null));
	}

	@ExceptionHandler(TransactionNotFoundException.class)
	ResponseEntity<ApiError> missing(TransactionNotFoundException ex) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError("not_found", null));
	}

	@ExceptionHandler(DuplicateExternalIdException.class)
	ResponseEntity<ApiError> duplicate(DuplicateExternalIdException ex) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiError("duplicate_external_id", ex.existingId()));
	}

}
