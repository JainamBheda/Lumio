package com.lumio.outreach.domain;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.UnsupportedEncodingException;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;

import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;

/**
 * One email ready to hand to Gmail: the approved subject and text, Lumio's footer, and both RFC 8058 one-click
 * unsubscribe headers. Built as {@code multipart/alternative} with a plain text part and an HTML part that Lumio renders
 * from the same text ({@link EmailHtml}).
 *
 * @param unsubscribeUrl the HTTPS one-click opt-out address for the recipient (List-Unsubscribe)
 */
public record OutgoingEmail(String fromAddress, String fromName, String toAddress, String toName, String subject,
		String text, String footer, String unsubscribeUrl) {

	/** The separator the drafts page shows between the email and the footer. */
	public static final String FOOTER_SEPARATOR = "\n\n--\n";

	public String plainBody() {
		String body = text == null ? "" : text.strip();
		return footer == null || footer.isBlank() ? body : body + FOOTER_SEPARATOR + footer.strip();
	}

	/** The message as RFC 5322 bytes. */
	public byte[] toMime(Instant now) {
		try {
			String domain = fromAddress.substring(fromAddress.indexOf('@') + 1).toLowerCase(Locale.ROOT);
			String messageId = "<" + UUID.randomUUID() + "@" + domain + ">";
			MimeMessage message = new MimeMessage(Session.getInstance(new Properties())) {
				@Override
				protected void updateMessageID() throws MessagingException {
					// Not from the local host name, which would leak this server's name.
					setHeader("Message-ID", messageId);
				}
			};
			message.setFrom(address(fromAddress, fromName));
			message.setRecipient(Message.RecipientType.TO, address(toAddress, toName));
			message.setSubject(oneLine(subject), "UTF-8");
			message.setSentDate(Date.from(now));
			if (unsubscribeUrl != null && !unsubscribeUrl.isBlank()) {
				message.setHeader("List-Unsubscribe", "<" + oneLine(unsubscribeUrl) + ">");
				message.setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
			}
			MimeBodyPart plain = new MimeBodyPart();
			plain.setText(plainBody(), "UTF-8", "plain");
			MimeBodyPart html = new MimeBodyPart();
			html.setText(EmailHtml.render(text, footer), "UTF-8", "html");
			MimeMultipart alternative = new MimeMultipart("alternative");
			alternative.addBodyPart(plain);
			alternative.addBodyPart(html);
			message.setContent(alternative);
			message.saveChanges();
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			message.writeTo(out);
			return out.toByteArray();
		}
		catch (MessagingException exception) {
			throw new IllegalArgumentException("The email could not be built", exception);
		}
		catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	private static InternetAddress address(String email, String name) throws MessagingException {
		InternetAddress address = new InternetAddress(email, true);
		String clean = oneLine(name);
		if (!clean.isEmpty()) {
			try {
				address.setPersonal(clean, "UTF-8");
			}
			catch (UnsupportedEncodingException exception) {
				throw new IllegalStateException(exception);
			}
		}
		return address;
	}

	/** Header values never carry line breaks or other control characters. */
	static String oneLine(String value) {
		return value == null ? "" : value.replaceAll("[\\p{Cntrl}]+", " ").strip();
	}
}
