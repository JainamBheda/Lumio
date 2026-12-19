package com.lumio.outreach.domain;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.UnsupportedEncodingException;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;

import jakarta.activation.DataHandler;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;

/**
 * One email ready to hand to Gmail: the approved subject and text, Lumio's footer, and both RFC 8058 one-click
 * unsubscribe headers. Built as {@code multipart/alternative} with a plain text part and an HTML part that Lumio renders
 * from the same text ({@link EmailHtml}); with an attachment, that goes inside a {@code multipart/mixed}.
 *
 * @param unsubscribeUrl the HTTPS one-click opt-out address for the recipient (List-Unsubscribe)
 * @param messageId the Message-ID header, with its angle brackets ({@link #newMessageId})
 * @param earlier the Message-IDs of the emails this one answers, oldest first; empty when it starts a conversation
 * @param attachment the file that goes with it, or null
 */
public record OutgoingEmail(String fromAddress, String fromName, String toAddress, String toName, String subject,
		String text, String footer, String unsubscribeUrl, String messageId, List<String> earlier,
		Attachment attachment) {

	public record Attachment(String filename, String mimeType, byte[] content) { }

	public OutgoingEmail {
		earlier = List.copyOf(earlier);
	}

	/** An email that starts a conversation, with nothing attached. */
	public OutgoingEmail(String fromAddress, String fromName, String toAddress, String toName, String subject, String text,
			String footer, String unsubscribeUrl) {
		this(fromAddress, fromName, toAddress, toName, subject, text, footer, unsubscribeUrl, newMessageId(fromAddress),
				List.of(), null);
	}

	/** A Message-ID in the sender's domain, not from the local host name, which would leak this server's name. */
	public static String newMessageId(String fromAddress) {
		return "<" + UUID.randomUUID() + "@" + fromAddress.substring(fromAddress.indexOf('@') + 1).toLowerCase(Locale.ROOT)
				+ ">";
	}

	public OutgoingEmail with(Attachment file) {
		return new OutgoingEmail(fromAddress, fromName, toAddress, toName, subject, text, footer, unsubscribeUrl, messageId,
				earlier, file);
	}

	/** The separator the drafts page shows between the email and the footer. */
	public static final String FOOTER_SEPARATOR = "\n\n--\n";

	public String plainBody() {
		String body = text == null ? "" : text.strip();
		return footer == null || footer.isBlank() ? body : body + FOOTER_SEPARATOR + footer.strip();
	}

	/** The message as RFC 5322 bytes. */
	public byte[] toMime(Instant now) {
		try {
			MimeMessage message = new MimeMessage(Session.getInstance(new Properties())) {
				@Override
				protected void updateMessageID() throws MessagingException {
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
			if (!earlier.isEmpty()) {
				message.setHeader("In-Reply-To", oneLine(earlier.get(earlier.size() - 1)));
				message.setHeader("References", oneLine(String.join(" ", earlier)));
			}
			MimeBodyPart plain = new MimeBodyPart();
			plain.setText(plainBody(), "UTF-8", "plain");
			MimeBodyPart html = new MimeBodyPart();
			html.setText(EmailHtml.render(text, footer), "UTF-8", "html");
			MimeMultipart alternative = new MimeMultipart("alternative");
			alternative.addBodyPart(plain);
			alternative.addBodyPart(html);
			message.setContent(attachment == null ? alternative : mixed(alternative, attachment));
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

	private static MimeMultipart mixed(MimeMultipart text, Attachment file) throws MessagingException {
		MimeBodyPart body = new MimeBodyPart();
		body.setContent(text);
		MimeBodyPart attached = new MimeBodyPart();
		attached.setDataHandler(new DataHandler(new ByteArrayDataSource(file.content(), oneLine(file.mimeType()))));
		attached.setDisposition(Part.ATTACHMENT);
		attached.setFileName(oneLine(file.filename()));
		attached.setHeader("Content-Transfer-Encoding", "base64");
		return new MimeMultipart("mixed", body, attached);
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
