package com.lumio.common.logging;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;

import static org.assertj.core.api.Assertions.assertThat;

class RequestContextFilterTest {

	private final RequestContextFilter filter = new RequestContextFilter();

	@AfterEach
	void clearMdc() {
		MDC.clear();
	}

	@Test
	void putsSafeContextInMdcAndClearsItAfterTheRequest() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/profile");
		request.setQueryString("token=secret");
		request.addHeader(RequestContext.TRACE_HEADER, "trace-123");
		MockHttpServletResponse response = new MockHttpServletResponse();
		AtomicReference<Map<String, String>> seen = new AtomicReference<>();
		FilterChain chain = (servletRequest, servletResponse) ->
				seen.set(Map.of(
						RequestContext.TRACE_ID, MDC.get(RequestContext.TRACE_ID),
						RequestContext.HTTP_METHOD, MDC.get(RequestContext.HTTP_METHOD),
						RequestContext.HTTP_PATH, MDC.get(RequestContext.HTTP_PATH)));

		filter.doFilter(request, response, chain);

		assertThat(seen.get()).containsEntry(RequestContext.TRACE_ID, "trace-123")
				.containsEntry(RequestContext.HTTP_METHOD, "POST")
				.containsEntry(RequestContext.HTTP_PATH, "/api/v1/profile");
		assertThat(response.getHeader(RequestContext.TRACE_HEADER)).isEqualTo("trace-123");
		assertThat(MDC.get(RequestContext.TRACE_ID)).isNull();
		assertThat(MDC.get(RequestContext.HTTP_PATH)).isNull();
	}

	@Test
	void rejectsUnsafeTraceHeaderAndExcludesQueryString() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/jobs");
		request.setQueryString("token=secret");
		request.addHeader(RequestContext.TRACE_HEADER, "bad\ntrace id");
		MockHttpServletResponse response = new MockHttpServletResponse();
		AtomicReference<String> trace = new AtomicReference<>();
		FilterChain chain = (servletRequest, servletResponse) -> trace.set(MDC.get(RequestContext.TRACE_ID));

		filter.doFilter(request, response, chain);

		assertThat(trace.get()).matches("[0-9a-f-]{36}");
		assertThat(trace.get()).doesNotContain("\n");
		assertThat(response.getHeader(RequestContext.TRACE_HEADER)).isEqualTo(trace.get());
	}

}
