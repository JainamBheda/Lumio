package com.lumio.ai.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.lumio.ai.api.TextProvider;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/** Streaming and cached-token reporting against a local server that answers like each provider. */
class StreamingProviderTest {

	private final JsonMapper mapper = new JsonMapper();
	private final AtomicReference<String> reply = new AtomicReference<>();
	private final AtomicReference<String> request = new AtomicReference<>();
	private final AtomicReference<String> path = new AtomicReference<>();
	private final AtomicInteger status = new AtomicInteger(200);
	private HttpServer server;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			path.set(exchange.getRequestURI().toString());
			byte[] body = reply.get().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
			exchange.sendResponseHeaders(status.get(), body.length);
			try (var out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private String base() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/";
	}

	@Test
	void groqStreamsTextPiecesAndReadsUsageFromTheLastChunk() {
		reply.set("""
				data: {"choices":[{"delta":{"role":"assistant"}}]}

				data: {"choices":[{"delta":{"content":"Subject: Hi"}}]}

				data: {"choices":[{"delta":{"content":"\\n\\nHello team,"}}]}

				: keep-alive

				data: {"choices":[],"x_groq":{"usage":{"prompt_tokens":900,"completion_tokens":40,"prompt_tokens_details":{"cached_tokens":640}}}}

				data: [DONE]

				""");
		var groq = new GroqTextProvider(mapper, base() + "chat", "key", "openai/gpt-oss-120b", true, true);
		List<String> pieces = new ArrayList<>();

		TextProvider.Completion completion = groq.stream("system", "user", 500, pieces::add);

		assertThat(pieces).containsExactly("Subject: Hi", "\n\nHello team,");
		assertThat(completion.text()).isEqualTo("Subject: Hi\n\nHello team,");
		assertThat(completion.inputTokens()).isEqualTo(900);
		assertThat(completion.outputTokens()).isEqualTo(40);
		assertThat(completion.cachedInputTokens()).isEqualTo(640);
		assertThat(mapper.readTree(request.get()).path("stream").asBoolean()).isTrue();
		assertThat(mapper.readTree(request.get()).path("stream_options").path("include_usage").asBoolean()).isTrue();
	}

	@Test
	void groqAsksForJsonWhenNotStreamingAndReportsCachedTokens() {
		reply.set("""
				{"choices":[{"message":{"content":"{\\"body\\":\\"x\\"}"}}],
				 "usage":{"prompt_tokens":10,"completion_tokens":2,"prompt_tokens_details":{"cached_tokens":8}}}""");
		var groq = new GroqTextProvider(mapper, base() + "chat", "key", "openai/gpt-oss-120b", true, true);

		TextProvider.Completion completion = groq.complete("system", "user", 500);

		assertThat(completion.cachedInputTokens()).isEqualTo(8);
		assertThat(mapper.readTree(request.get()).path("response_format").path("type").asString()).isEqualTo("json_object");
	}

	@Test
	void geminiSkipsThoughtsAndKeepsTheLatestUsage() {
		reply.set("""
				data: {"candidates":[{"content":{"parts":[{"text":"thinking...","thought":true}]}}],"usageMetadata":{"promptTokenCount":700}}

				data: {"candidates":[{"content":{"parts":[{"text":"Subject: Hi"}]}}],"usageMetadata":{"promptTokenCount":700,"candidatesTokenCount":3}}

				data: {"candidates":[{"content":{"parts":[{"text":"\\n\\nHello"}]}}],"usageMetadata":{"promptTokenCount":700,"candidatesTokenCount":9,"thoughtsTokenCount":5,"cachedContentTokenCount":512}}

				""");
		var gemini = new GeminiTextProvider(mapper, base() + "models/", "key", "flash", true, true);
		List<String> pieces = new ArrayList<>();

		TextProvider.Completion completion = gemini.stream("system", "user", 500, pieces::add);

		assertThat(pieces).containsExactly("Subject: Hi", "\n\nHello");
		assertThat(completion.inputTokens()).isEqualTo(700);
		assertThat(completion.outputTokens()).isEqualTo(14);
		assertThat(completion.cachedInputTokens()).isEqualTo(512);
		assertThat(path.get()).isEqualTo("/models/flash:streamGenerateContent?alt=sse");
	}

	@Test
	void anErrorStatusFailsTheStream() {
		status.set(429);
		reply.set("{\"error\":\"slow down\"}");
		var groq = new GroqTextProvider(mapper, base() + "chat", "key", "openai/gpt-oss-120b", true, true);

		assertThatThrownBy(() -> groq.stream("system", "user", 500, piece -> { }))
				.isInstanceOf(IllegalStateException.class).hasMessage("HTTP_429");
	}
}
