package com.navan.billingservice.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;

class RequestCorrelationFilterTest {

	private static final String SENTINEL = "flt-secret-sentinel";

	private final RequestCorrelationFilter filter = new RequestCorrelationFilter();

	private final Logger logger = (Logger) org.slf4j.LoggerFactory.getLogger(RequestCorrelationFilter.class);

	private final ListAppender<ILoggingEvent> events = new ListAppender<>();

	private Level previousLevel;

	@BeforeEach
	void captureLogs() {
		previousLevel = logger.getLevel();
		logger.setLevel(Level.DEBUG);
		events.start();
		logger.addAppender(events);
	}

	@AfterEach
	void restoreLogs() {
		logger.detachAppender(events);
		logger.setLevel(previousLevel);
		MDC.clear();
	}

	@Test
	void acceptsASafeRequestIdAndClearsItAfterTheCall() throws Exception {
		MockHttpServletRequest request = request("GET", "/transactions");
		request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, "req_123.abc-OK");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, (servletRequest, servletResponse) -> {
			assertThat(MDC.get(RequestCorrelationFilter.REQUEST_ID)).isEqualTo("req_123.abc-OK");
			assertThat(MDC.get(RequestCorrelationFilter.OPERATION)).isEqualTo("transaction.list");
			http(servletResponse).setStatus(200);
		});

		assertThat(response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER)).isEqualTo("req_123.abc-OK");
		assertThat(MDC.get(RequestCorrelationFilter.REQUEST_ID)).isNull();
		assertThat(MDC.get(RequestCorrelationFilter.OPERATION)).isNull();
		assertThat(events.list).singleElement().satisfies(event -> {
			assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
			assertThat(event.getFormattedMessage()).contains("operation=transaction.list");
			assertThat(event.getFormattedMessage()).contains("status=200");
			assertThat(event.getThrowableProxy()).isNull();
		});
	}

	@Test
	void replacesAnUnsafeRequestIdAndOmitsTheBodyAndQuery() throws Exception {
		MockHttpServletRequest request = request("POST", "/transactions");
		request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, "bad\nexternal_id=" + SENTINEL);
		request.setQueryString("external_id=" + SENTINEL);
		request.setContent(("{\"external_id\":\"" + SENTINEL + "\",\"metadata\":{\"street\":\"secret street\"}}")
				.getBytes(StandardCharsets.UTF_8));
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, (servletRequest, servletResponse) -> http(servletResponse).setStatus(201));

		String requestId = response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER);
		assertThat(requestId).isNotBlank();
		assertThat(UUID.fromString(requestId)).isNotNull();
		assertThat(messages()).doesNotContain(SENTINEL).doesNotContain("secret street").doesNotContain("metadata");
	}

	@Test
	void warnsForADuplicateConflictWithoutAStackTrace() throws Exception {
		MockHttpServletRequest request = request("POST", "/transactions");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, (servletRequest, servletResponse) -> {
			servletRequest.setAttribute(RequestCorrelationFilter.ERROR_CODE, "duplicate_external_id");
			http(servletResponse).setStatus(409);
		});

		assertThat(events.list).singleElement().satisfies(event -> {
			assertThat(event.getLevel()).isEqualTo(Level.WARN);
			assertThat(event.getThrowableProxy()).isNull();
			assertThat(event.getFormattedMessage()).contains("operation=transaction.create");
			assertThat(event.getFormattedMessage()).contains("status=409");
			assertThat(event.getFormattedMessage()).contains("error=duplicate_external_id");
			assertThat(event.getFormattedMessage()).contains("durationMs=");
			assertThat(event.getFormattedMessage()).doesNotContain(SENTINEL);
		});
	}

	@Test
	void logsTheResourceIdForATransactionRead() throws Exception {
		String id = "3fa85f64-5717-4562-b3fc-2c963f66afa6";
		MockHttpServletRequest request = request("GET", "/transactions/" + id);
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, (servletRequest, servletResponse) -> http(servletResponse).setStatus(200));

		assertThat(messages()).contains("operation=transaction.get").contains("resourceId=" + id);
	}

	@Test
	void doesNotLogAFiveHundredResponseThatWasAlreadyLogged() throws Exception {
		MockHttpServletRequest request = request("PATCH", "/invoices/3fa85f64-5717-4562-b3fc-2c963f66afa6");
		request.setAttribute(RequestCorrelationFilter.FAILURE_LOGGED, true);
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, (servletRequest, servletResponse) -> http(servletResponse).setStatus(500));

		assertThat(events.list).isEmpty();
	}

	@Test
	void logsAnUnmarkedFiveHundredResponseOnceWithoutAStackTrace() throws Exception {
		MockHttpServletRequest request = request("DELETE", "/transactions/3fa85f64-5717-4562-b3fc-2c963f66afa6");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, (servletRequest, servletResponse) -> http(servletResponse).setStatus(500));

		assertThat(events.list).singleElement().satisfies(event -> {
			assertThat(event.getLevel()).isEqualTo(Level.ERROR);
			assertThat(event.getThrowableProxy()).isNull();
			assertThat(event.getFormattedMessage()).contains("operation=transaction.delete");
			assertThat(event.getFormattedMessage()).contains("error=internal_error");
		});
	}

	@Test
	void clearsContextWhenTheChainFails() {
		MockHttpServletRequest request = request("GET", "/health");
		request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, "req-health");

		assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(), (servletRequest, servletResponse) -> {
			throw new ServletException("boom");
		})).isInstanceOf(ServletException.class);

		assertThat(MDC.get(RequestCorrelationFilter.REQUEST_ID)).isNull();
		assertThat(messages()).doesNotContain("/health");
	}

	@Test
	void namesInvoiceOperations() {
		assertThat(RequestCorrelationFilter.operation("POST", "/invoices")).isEqualTo("invoice.create");
		assertThat(RequestCorrelationFilter.operation("GET", "/invoices")).isEqualTo("invoice.list");
		assertThat(RequestCorrelationFilter.operation("GET", "/invoices/3fa85f64-5717-4562-b3fc-2c963f66afa6"))
				.isEqualTo("invoice.get");
		assertThat(RequestCorrelationFilter.operation("PATCH", "/invoices/3fa85f64-5717-4562-b3fc-2c963f66afa6"))
				.isEqualTo("invoice.replace");
		assertThat(RequestCorrelationFilter.operation("DELETE", "/invoices/3fa85f64-5717-4562-b3fc-2c963f66afa6"))
				.isEqualTo("invoice.delete");
		assertThat(RequestCorrelationFilter.operation("OPTIONS", "/transactions")).isEqualTo("OPTIONS");
	}

	private static MockHttpServletRequest request(String method, String path) {
		return new MockHttpServletRequest(method, path);
	}

	private static HttpServletResponse http(jakarta.servlet.ServletResponse response) {
		return (HttpServletResponse) response;
	}

	private String messages() {
		return events.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("", (left, right) -> left + "\n" + right);
	}

}
