package com.lumio.outreach.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Properties;

import org.junit.jupiter.api.Test;

import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;

/** Every name and address here is made up, on reserved .example domains. */
class OutgoingEmailTest {

	private static final String TEXT = """
			Hi Meera,

			Your listing asks for Java & Kafka. At Acme I:
			- cut p95 latency by 40%
			- shipped <invoicing> for 200 customers

			Best regards,
			Asha Rao""";
	private static final String FOOTER = "Sent through Lumio. To stop all email, open https://lumio.example/opt-out?t=o1.abc.def.";

	@Test
	void theHtmlIsEscapedTextWithParagraphsListsAndLinks() {
		String html = EmailHtml.render(TEXT, FOOTER);

		assertThat(html).contains("<p style=\"margin:0 0 12px\">Hi Meera,</p>")
				.contains("Your listing asks for Java &amp; Kafka. At Acme I:</p><ul")
				.contains("<li>cut p95 latency by 40%</li><li>shipped &lt;invoicing&gt; for 200 customers</li></ul>")
				.contains("Best regards,<br>Asha Rao")
				.contains("<a href=\"https://lumio.example/opt-out?t=o1.abc.def\">https://lumio.example/opt-out?t=o1.abc.def</a>.")
				.doesNotContain("<invoicing>");
		assertThat(EmailHtml.render("<script>alert('x')</script> \"quoted\"", null))
				.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &quot;quoted&quot;").doesNotContain("<script>");
		assertThat(EmailHtml.inline("see http://a.example/x?y=1&z=\"2\"")).isEqualTo(
				"see <a href=\"http://a.example/x?y=1&amp;z=\">http://a.example/x?y=1&amp;z=</a>&quot;2&quot;");
	}

	@Test
	void theMessageIsMultipartAlternativeWithOneClickUnsubscribeHeaders() throws Exception {
		OutgoingEmail email = new OutgoingEmail("asha.rao@mail.example", "Asha Rao", "talent@northwind.example",
				"Meera Iyer", "Java & Kafka for your Backend Engineer role — Asha", TEXT, FOOTER,
				"https://api.lumio.example/api/v1/opt-out/one-click?t=o1.abc.def");

		byte[] bytes = email.toMime(Instant.parse("2026-12-07T10:00:00Z"));
		MimeMessage parsed = new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(bytes));

		assertThat(((InternetAddress) parsed.getFrom()[0]).getAddress()).isEqualTo("asha.rao@mail.example");
		assertThat(((InternetAddress) parsed.getFrom()[0]).getPersonal()).isEqualTo("Asha Rao");
		assertThat(((InternetAddress) parsed.getAllRecipients()[0]).getAddress()).isEqualTo("talent@northwind.example");
		assertThat(parsed.getSubject()).isEqualTo("Java & Kafka for your Backend Engineer role — Asha");
		assertThat(parsed.getHeader("List-Unsubscribe", null))
				.isEqualTo("<https://api.lumio.example/api/v1/opt-out/one-click?t=o1.abc.def>");
		assertThat(parsed.getHeader("List-Unsubscribe-Post", null)).isEqualTo("List-Unsubscribe=One-Click");
		assertThat(parsed.getHeader("Message-ID", null)).endsWith("@mail.example>");
		MimeMultipart parts = (MimeMultipart) parsed.getContent();
		assertThat(parts.getContentType()).startsWith("multipart/alternative");
		assertThat(parts.getCount()).isEqualTo(2);
		assertThat(parts.getBodyPart(0).isMimeType("text/plain")).isTrue();
		assertThat((String) parts.getBodyPart(0).getContent()).contains("Asha Rao\n\n--\nSent through Lumio.")
				.contains("- cut p95 latency by 40%");
		assertThat(parts.getBodyPart(1).isMimeType("text/html")).isTrue();
		assertThat((String) parts.getBodyPart(1).getContent()).contains("<li>cut p95 latency by 40%</li>");
	}

	@Test
	void aFileIsAttachedBesideTheTextAndAFollowUpNamesTheEmailsItAnswers() throws Exception {
		byte[] file = new byte[200_000];
		new java.util.Random(7).nextBytes(file);
		String id = OutgoingEmail.newMessageId("asha.rao@Mail.example");
		OutgoingEmail email = new OutgoingEmail("asha.rao@mail.example", "Asha Rao", "talent@northwind.example", null, "Re: Hi",
				TEXT, FOOTER, null, id, java.util.List.of("<one@mail.example>", "<two@mail.example>"), null)
				.with(new OutgoingEmail.Attachment("Asha Rao \u2013 CV\r\nX-Evil: 1.pdf", "application/pdf", file));

		byte[] bytes = email.toMime(Instant.now());
		MimeMessage parsed = new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(bytes));

		assertThat(id).endsWith("@mail.example>");
		assertThat(parsed.getHeader("Message-ID", null)).isEqualTo(id);
		assertThat(parsed.getHeader("In-Reply-To", null)).isEqualTo("<two@mail.example>");
		assertThat(parsed.getHeader("References", null)).isEqualTo("<one@mail.example> <two@mail.example>");
		MimeMultipart mixed = (MimeMultipart) parsed.getContent();
		assertThat(mixed.getContentType()).startsWith("multipart/mixed");
		assertThat(mixed.getCount()).isEqualTo(2);
		MimeMultipart text = (MimeMultipart) mixed.getBodyPart(0).getContent();
		assertThat(text.getContentType()).startsWith("multipart/alternative");
		assertThat((String) text.getBodyPart(0).getContent()).contains("- cut p95 latency by 40%");
		assertThat(mixed.getBodyPart(1).getDisposition()).isEqualTo("attachment");
		assertThat(mixed.getBodyPart(1).isMimeType("application/pdf")).isTrue();
		assertThat(mixed.getBodyPart(1).getFileName()).isEqualTo("Asha Rao \u2013 CV X-Evil: 1.pdf");
		assertThat(mixed.getBodyPart(1).getHeader("X-Evil")).isNull();
		assertThat(mixed.getBodyPart(1).getInputStream().readAllBytes()).isEqualTo(file);
	}

	@Test
	void lineBreaksNeverReachAHeader() throws Exception {
		OutgoingEmail email = new OutgoingEmail("a@mail.example", "Asha\r\nBcc: x@evil.example", "b@co.example", null,
				"Hello\r\nBcc: x@evil.example", "Body", null, null);

		String raw = new String(email.toMime(Instant.now()), StandardCharsets.UTF_8);
		MimeMessage parsed = new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)));

		assertThat(parsed.getHeader("Bcc")).isNull();
		assertThat(parsed.getHeader("List-Unsubscribe")).isNull();
		assertThat(parsed.getSubject()).isEqualTo("Hello Bcc: x@evil.example");
		assertThat(OutgoingEmail.oneLine(" a\tb\nc ")).isEqualTo("a b c");
	}
}
