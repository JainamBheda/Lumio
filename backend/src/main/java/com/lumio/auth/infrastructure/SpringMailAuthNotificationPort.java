package com.lumio.auth.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import com.lumio.auth.api.AuthProperties;
import com.lumio.auth.domain.AuthNotificationPort;

/** SMTP adapter for auth links. Raw tokens are placed in the message body only. */
@Component
public final class SpringMailAuthNotificationPort implements AuthNotificationPort {

	private static final Logger log = LoggerFactory.getLogger(SpringMailAuthNotificationPort.class);

	private final JavaMailSender mailSender;
	private final AuthProperties properties;

	public SpringMailAuthNotificationPort(JavaMailSender mailSender, AuthProperties properties) {
		this.mailSender = mailSender;
		this.properties = properties;
	}

	@Override
	public void sendEmailVerification(String email, String rawToken) {
		String link = link("/verify-email", rawToken);
		send(email, "Verify your Lumio email",
				"Verify your email address: " + link + "\n\nThis link expires soon and can be used once.");
	}

	@Override
	public void sendPasswordReset(String email, String rawToken) {
		String link = link("/reset-password", rawToken);
		send(email, "Reset your Lumio password",
				"Reset your password: " + link + "\n\nThis link expires soon and can be used once. "
						+ "If you did not request it, you can ignore this message.");
	}

	private String link(String path, String rawToken) {
		String base = properties.baseUrl() == null ? "" : properties.baseUrl().replaceAll("/+$", "");
		return base + path + "?token=" + rawToken;
	}

	private void send(String recipient, String subject, String body) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom("no-reply@lumio.app");
		message.setTo(recipient);
		message.setSubject(subject);
		message.setText(body);
		try {
			mailSender.send(message);
		}
		catch (MailException exception) {
			// Only the exception type is logged: messages can contain addresses or links.
			log.warn("Auth email delivery failed ({})", exception.getClass().getSimpleName());
		}
	}

}
