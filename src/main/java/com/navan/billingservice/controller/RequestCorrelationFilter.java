package com.navan.billingservice.controller;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestCorrelationFilter extends OncePerRequestFilter {

	static final String REQUEST_ID = "requestId";

	static final String OPERATION = "operation";

	static final String ERROR_CODE = "apiErrorCode";

	static final String FAILURE_LOGGED = "apiFailureLogged";

	static final String REQUEST_ID_HEADER = "X-Request-Id";

	private static final Pattern SAFE_REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

	private static final Pattern RESOURCE_ID = Pattern.compile(
			"/(?:transactions|invoices)/([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})/?$");

	private static final Logger log = LoggerFactory.getLogger(RequestCorrelationFilter.class);

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {
		String requestId = requestId(request.getHeader(REQUEST_ID_HEADER));
		String operation = operation(request.getMethod(), path(request));
		MDC.put(REQUEST_ID, requestId);
		MDC.put(OPERATION, operation);
		response.setHeader(REQUEST_ID_HEADER, requestId);
		long started = System.nanoTime();
		try {
			filterChain.doFilter(request, response);
		}
		finally {
			try {
				logAccess(request, response, requestId, operation, started);
			}
			finally {
				MDC.remove(REQUEST_ID);
				MDC.remove(OPERATION);
			}
		}
	}

	private static void logAccess(
			HttpServletRequest request,
			HttpServletResponse response,
			String requestId,
			String operation,
			long started) {
		int status = response.getStatus();
		long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
		String resourceId = resourceId(path(request));
		if (status >= 500) {
			if (request.getAttribute(FAILURE_LOGGED) == null) {
				log.error(
						"requestId={} operation={} resourceId={} status={} durationMs={} error=internal_error",
						requestId,
						operation,
						resourceId,
						status,
						durationMs);
			}
			return;
		}
		if (status >= 400) {
			log.warn(
					"requestId={} operation={} resourceId={} status={} durationMs={} error={}",
					requestId,
					operation,
					resourceId,
					status,
					durationMs,
					request.getAttribute(ERROR_CODE));
			return;
		}
		log.debug(
				"requestId={} operation={} resourceId={} status={} durationMs={}",
				requestId,
				operation,
				resourceId,
				status,
				durationMs);
	}

	private static String requestId(String header) {
		if (header != null && SAFE_REQUEST_ID.matcher(header).matches()) {
			return header;
		}
		return UUID.randomUUID().toString();
	}

	private static String path(HttpServletRequest request) {
		String uri = request.getRequestURI();
		return uri == null ? "" : uri;
	}

	static String operation(String method, String path) {
		boolean transaction = "/transactions".equals(path) || path.startsWith("/transactions/");
		boolean invoice = "/invoices".equals(path) || path.startsWith("/invoices/");
		if (!transaction && !invoice) {
			return method;
		}
		String resource = transaction ? "transaction" : "invoice";
		boolean item = resourceId(path) != null;
		return switch (method) {
			case "POST" -> resource + ".create";
			case "PATCH" -> transaction ? "transaction.patch" : "invoice.replace";
			case "DELETE" -> resource + ".delete";
			case "GET" -> resource + (item ? ".get" : ".list");
			default -> method;
		};
	}

	private static String resourceId(String path) {
		Matcher matcher = RESOURCE_ID.matcher(path);
		if (!matcher.find()) {
			return null;
		}
		return matcher.group(1);
	}

}
