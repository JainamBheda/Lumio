package com.lumio.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.sun.net.httpserver.HttpServer;

import com.lumio.jobs.infrastructure.CareersPageReader;

import tools.jackson.databind.json.JsonMapper;

/** Openings read from pages without structured data, against a stub model: only the page's own words are kept. */
@SpringBootTest(properties = {"lumio.ai.enabled=true", "lumio.ai.provider=groq", "lumio.ai.groq-api-key=stub-key",
		"lumio.ai.groq-data-terms-reviewed=true", "lumio.ai.groq-privacy-reviewed=true", "lumio.ai.monthly-platform-limit=3",
		"lumio.jobs.import-registry-on-startup=false"})
@Testcontainers
class CareersPageReaderIT {

	private static final URI PAGE = URI.create("https://acme.example/careers/junior-developer");
	private static final String HTML = "<html><head><title>x</title></head><body><nav>Home</nav><h1>Junior  Developer</h1><p>Pune, India</p><p>"
			+ "You will write Java services with the platform team. ".repeat(10) + "</p></body></html>";
	private static final AtomicReference<String> REPLY = new AtomicReference<>();
	private static final AtomicInteger CALLS = new AtomicInteger();
	private static final HttpServer PROVIDER = start();

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@DynamicPropertySource
	static void provider(DynamicPropertyRegistry registry) {
		registry.add("lumio.ai.groq-url", () -> "http://127.0.0.1:" + PROVIDER.getAddress().getPort() + "/chat");
	}

	@AfterAll
	static void stop() {
		PROVIDER.stop(0);
	}

	@Autowired private CareersPageReader reader;
	@Autowired private JdbcTemplate jdbc;

	@BeforeEach
	void clean() {
		jdbc.execute("TRUNCATE careers_page_readings, ai_usage");
		CALLS.set(0);
	}

	@Test
	void keepsWhatThePageSaysAndAsksAboutAPageOnce() {
		REPLY.set("{\"opening\":true,\"title\":\"Junior Developer\",\"location\":\"Pune, India\"}");

		var first = reader.start().read(PAGE, HTML);
		var second = reader.start().read(PAGE, HTML);

		assertThat(first.title()).isEqualTo("Junior Developer");
		assertThat(first.location()).isEqualTo("Pune, India");
		assertThat(first.applyUrl()).isEqualTo(PAGE.toString());
		assertThat(first.description()).contains("Java services").doesNotContain("Home");
		assertThat(first.publishedAt()).isNull();
		assertThat(second.externalId()).isEqualTo(first.externalId());
		assertThat(CALLS.get()).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_usage WHERE user_id IS NULL AND status='COMPLETED'", Integer.class)).isEqualTo(1);
		// The page is still there but the opening is not.
		assertThat(reader.start().read(PAGE, HTML.replace("Junior  Developer", "This role is closed"))).isNull();
	}

	@Test
	void inventedTitlesAreRefusedAndInventedPlacesAreDropped() {
		REPLY.set("{\"opening\":true,\"title\":\"Senior Architect\",\"location\":\"Pune, India\"}");
		assertThat(reader.start().read(PAGE, HTML)).isNull();
		assertThat(jdbc.queryForObject("SELECT status FROM ai_usage", String.class)).isEqualTo("REJECTED");

		REPLY.set("{\"opening\":true,\"title\":\"Junior Developer\",\"location\":\"Mumbai\"}");
		assertThat(reader.start().read(URI.create(PAGE + "-2"), HTML).location()).isEmpty();
	}

	@Test
	void stopsAskingAtItsOwnMonthlyLimitOrWhenTheModelFails() {
		REPLY.set("{\"opening\":false}");
		for (int i = 0; i < 6; i++) assertThat(reader.start().read(URI.create(PAGE + "-" + i), HTML)).isNull();
		assertThat(CALLS.get()).isEqualTo(3);

		jdbc.execute("TRUNCATE careers_page_readings, ai_usage");
		CALLS.set(0);
		REPLY.set("not json");
		var session = reader.start();
		assertThat(session.read(PAGE, HTML)).isNull();
		assertThat(session.read(URI.create(PAGE + "-9"), HTML)).isNull();
		assertThat(CALLS.get()).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM careers_page_readings", Integer.class)).isZero();
	}

	private static HttpServer start() {
		try {
			var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/chat", exchange -> {
				exchange.getRequestBody().readAllBytes();
				CALLS.incrementAndGet();
				var root = new JsonMapper().createObjectNode();
				root.putArray("choices").addObject().putObject("message").put("content", REPLY.get());
				byte[] body = root.toString().getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, body.length);
				try (var out = exchange.getResponseBody()) {
					out.write(body);
				}
			});
			server.start();
			return server;
		}
		catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
