package com.lumio.alerts.infrastructure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import com.lumio.alerts.domain.AlertEmail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/** Sends an alert through the server's SMTP account, with the one-click stop headers of RFC 8058. */
@Component
public class JobAlertMailer {

	private final JavaMailSender mail;
	private final InternetAddress from;

	public JobAlertMailer(JavaMailSender mail,
			@Value("${lumio.alerts.from:Pentalamp <no-reply@lumio.app>}") String from) {
		this.mail = mail;
		try {
			// Docker strips quotes around a value in an env file; Spring, reading .env as properties, keeps them.
			this.from = new InternetAddress(from.strip().replaceAll("^\"(.*)\"$", "$1"), true);
		}
		catch (AddressException exception) {
			throw new IllegalStateException(
					"LUMIO_ALERTS_FROM must be an email address, such as Pentalamp <jobs@example.com>", exception);
		}
	}

	public void send(String recipient, AlertEmail email, String oneClickUrl) throws MailException {
		MimeMessage message = mail.createMimeMessage();
		try {
			MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
			helper.setFrom(from);
			helper.setTo(recipient);
			helper.setSubject(email.subject());
			helper.setText(email.text(), email.html());
			message.setHeader("List-Unsubscribe", "<" + oneClickUrl + ">");
			message.setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
		}
		catch (MessagingException exception) {
			throw new MailPreparationException(exception);
		}
		mail.send(message);
	}
}
