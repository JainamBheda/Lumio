package com.lumio.common.logging;

import java.io.IOException;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Populates request-scoped MDC fields and returns the trace id to the caller.
 *
 * <p>The query string is deliberately excluded: it can contain secrets. MDC is
 * cleared in a {@code finally} block so thread-pool reuse cannot leak a request's
 * context into the next one.
 */
@Component("lumioRequestContextFilter")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestContextFilter extends OncePerRequestFilter {

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain filterChain) throws ServletException, IOException {
		String traceId = RequestContext.sanitizeTraceId(request.getHeader(RequestContext.TRACE_HEADER));

		MDC.put(RequestContext.TRACE_ID, traceId);
		MDC.put(RequestContext.HTTP_METHOD, RequestContext.sanitizeValue(request.getMethod()));
		MDC.put(RequestContext.HTTP_PATH, RequestContext.sanitizeValue(request.getRequestURI()));
		response.setHeader(RequestContext.TRACE_HEADER, traceId);

		try {
			filterChain.doFilter(request, response);
		}
		finally {
			MDC.clear();
		}
	}

}
