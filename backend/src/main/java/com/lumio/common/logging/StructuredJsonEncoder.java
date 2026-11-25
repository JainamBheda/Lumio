package com.lumio.common.logging;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.event.KeyValuePair;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.encoder.EncoderBase;

/**
 * One JSON object per log event, with stable field names and redacted values.
 *
 * <p>Trace and HTTP fields are promoted to top-level keys. Remaining MDC values,
 * key/value pairs, and exception details are redacted before serialization.
 */
public class StructuredJsonEncoder extends EncoderBase<ILoggingEvent> {

	private static final byte[] FALLBACK = "{\"level\":\"ERROR\",\"message\":\"Log serialization failed\"}\n"
			.getBytes(StandardCharsets.UTF_8);

	private static final ObjectMapper MAPPER = new JsonMapper();

	@Override
	public byte[] headerBytes() {
		return new byte[0];
	}

	@Override
	public byte[] footerBytes() {
		return new byte[0];
	}

	@Override
	public byte[] encode(ILoggingEvent event) {
		Map<String, Object> fields = new LinkedHashMap<>();
		Instant instant = event.getInstant() != null
				? event.getInstant()
				: Instant.ofEpochMilli(event.getTimeStamp());
		fields.put("timestamp", instant.toString());
		fields.put("level", event.getLevel().toString());
		fields.put("logger", event.getLoggerName());
		fields.put("thread", event.getThreadName());
		fields.put("message", PiiRedactor.redact(event.getFormattedMessage()));

		Map<String, String> mdc = PiiRedactor.redact(event.getMDCPropertyMap());
		promote(fields, mdc, RequestContext.TRACE_ID, "traceId");
		promote(fields, mdc, RequestContext.HTTP_METHOD, "http.method");
		promote(fields, mdc, RequestContext.HTTP_PATH, "http.path");
		if (!mdc.isEmpty()) {
			fields.put("mdc", mdc);
		}

		Map<String, Object> keyValues = redactKeyValues(event.getKeyValuePairs());
		if (!keyValues.isEmpty()) {
			fields.put("kvp", keyValues);
		}

		IThrowableProxy throwable = event.getThrowableProxy();
		if (throwable != null) {
			fields.put("exception", describe(throwable));
		}

		try {
			byte[] json = MAPPER.writeValueAsBytes(fields);
			byte[] line = Arrays.copyOf(json, json.length + 1);
			line[json.length] = '\n';
			return line;
		}
		catch (JacksonException exception) {
			return FALLBACK;
		}
	}

	private static void promote(Map<String, Object> fields, Map<String, String> mdc, String mdcKey, String field) {
		String value = mdc.remove(mdcKey);
		if (value != null && !value.isBlank()) {
			fields.put(field, value);
		}
	}

	private static Map<String, Object> redactKeyValues(List<KeyValuePair> pairs) {
		Map<String, Object> result = new LinkedHashMap<>();
		if (pairs == null) {
			return result;
		}
		for (KeyValuePair pair : pairs) {
			if (pair.value != null) {
				result.put(PiiRedactor.redact(pair.key), PiiRedactor.redact(String.valueOf(pair.value)));
			}
		}
		return result;
	}

	private static Map<String, Object> describe(IThrowableProxy throwable) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("type", throwable.getClassName());
		result.put("message", PiiRedactor.redact(throwable.getMessage()));
		result.put("stackTrace", PiiRedactor.redact(stackTrace(throwable)));
		return result;
	}

	private static String stackTrace(IThrowableProxy throwable) {
		StringBuilder trace = new StringBuilder();
		IThrowableProxy current = throwable;
		while (current != null && trace.length() < 32_000) {
			trace.append(current.getClassName()).append(": ").append(current.getMessage()).append('\n');
			for (StackTraceElementProxy frame : current.getStackTraceElementProxyArray()) {
				trace.append("\tat ").append(frame.getStackTraceElement()).append('\n');
			}
			current = current.getCause();
		}
		return trace.toString();
	}

}
