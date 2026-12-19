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

import com.navan.billingservice.dto.CreateInvoiceRequest;
import com.navan.billingservice.dto.InvoiceResponse;
import com.navan.billingservice.dto.PageResponse;
import com.navan.billingservice.service.InvoiceService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/invoices")
public class InvoiceController {

	private final InvoiceService invoices;

	public InvoiceController(InvoiceService invoices) {
		this.invoices = invoices;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public InvoiceResponse create(@Valid @RequestBody CreateInvoiceRequest request) {
		return invoices.create(request);
	}

	@GetMapping("/{id}")
	public InvoiceResponse get(@PathVariable UUID id) {
		return invoices.get(id);
	}

	@GetMapping
	public PageResponse<InvoiceResponse> list(
			@RequestParam(name = "limit", required = false) Integer limit,
			@RequestParam(name = "offset", required = false) Integer offset) {
		PageQuery page = PageQuery.of(limit, offset);
		return invoices.list(page.limit(), page.offset());
	}

	@PatchMapping("/{id}")
	public InvoiceResponse replace(@PathVariable UUID id, @Valid @RequestBody CreateInvoiceRequest request) {
		return invoices.replace(id, request);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable UUID id) {
		invoices.delete(id);
	}

}
