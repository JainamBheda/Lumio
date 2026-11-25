package com.lumio.common.logging;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.LoggingEvent;

import static org.assertj.core.api.Assertions.assertThat;

class StructuredJsonEncoderTest {

	private final StructuredJsonEncoder encoder = new StructuredJsonEncoder();
	private final JsonMapper mapper = new JsonMapper();

	@Test
	void writesStructuredJsonWithRedactedMessageAndMdc() throws Exception {
		LoggingEvent event = event("Signup for aarav@example.com with password=hunter2", null);
		event.setMDCPropertyMap(Map.of(
				RequestContext.TRACE_ID, "trace-123",
				RequestContext.HTTP_METHOD, "POST",
				RequestContext.HTTP_PATH, "/api/v1/auth/register",
				"note", "call +91 98765 43210"));

		JsonNode json = mapper.readTree(encoder.encode(event));

		assertThat(json.get("level").asText()).isEqualTo("INFO");
		assertThat(json.get("logger").asText()).isEqualTo("test");
		assertThat(json.get("traceId").asText()).isEqualTo("trace-123");
		assertThat(json.get("http.method").asText()).isEqualTo("POST");
		assertThat(json.get("http.path").asText()).isEqualTo("/api/v1/auth/register");
		assertThat(json.get("message").asText()).isEqualTo("Signup for [REDACTED] with password=[REDACTED]");
		assertThat(json.get("mdc").get("note").asText()).isEqualTo("call [REDACTED]");
		assertThat(json.get("mdc").has(RequestContext.TRACE_ID)).isFalse();
	}

	@Test
	void redactsExceptionDetails() throws Exception {
		LoggingEvent event = event("Request failed", new IllegalStateException("password=secret"));

		JsonNode json = mapper.readTree(encoder.encode(event));
		JsonNode exception = json.get("exception");

		assertThat(exception.get("type").asText()).isEqualTo("java.lang.IllegalStateException");
		assertThat(exception.get("message").asText()).isEqualTo("password=[REDACTED]");
		assertThat(exception.get("stackTrace").asText()).doesNotContain("secret");
	}

	private static LoggingEvent event(String message, Throwable throwable) {
		return new LoggingEvent(null, (Logger) LoggerFactory.getLogger("test"), Level.INFO, message, throwable, null);
	}

}
