package com.navan.billingservice.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.navan.billingservice.dto.CreateTransactionRequest;
import com.navan.billingservice.dto.TransactionResponse;
import com.navan.billingservice.service.TransactionService;

import jakarta.validation.Valid;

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

}
