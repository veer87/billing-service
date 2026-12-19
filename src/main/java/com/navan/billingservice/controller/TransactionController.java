package com.navan.billingservice.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.navan.billingservice.dto.CreateTransactionRequest;
import com.navan.billingservice.dto.PageResponse;
import com.navan.billingservice.dto.TransactionResponse;
import com.navan.billingservice.exception.InvalidTransactionException;
import com.navan.billingservice.service.TransactionService;

import jakarta.validation.Valid;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/transactions")
public class TransactionController {

	private final TransactionService transactions;

	public TransactionController(TransactionService transactions) {
		this.transactions = transactions;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public TransactionResponse create(@Valid @RequestBody CreateTransactionRequest request) {
		return transactions.create(request);
	}

	@GetMapping("/{id}")
	public TransactionResponse get(@PathVariable UUID id) {
		return transactions.get(id);
	}

	@GetMapping
	public PageResponse<TransactionResponse> list(
			@RequestParam(name = "limit", required = false) Integer limit,
			@RequestParam(name = "offset", required = false) Integer offset) {
		PageQuery page = PageQuery.of(limit, offset);
		return transactions.list(page.limit(), page.offset());
	}

	@PatchMapping("/{id}")
	public TransactionResponse patch(@PathVariable UUID id, @RequestBody JsonNode body) {
		if (body == null || !body.isObject() || body.get("type") != null || body.get("external_id") != null) {
			throw new InvalidTransactionException("type and external_id cannot change");
		}
		return transactions.patch(id, body);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable UUID id) {
		transactions.delete(id);
	}

}
