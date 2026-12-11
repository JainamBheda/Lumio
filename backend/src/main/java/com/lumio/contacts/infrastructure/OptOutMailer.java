package com.lumio.contacts.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** Sends the confirmation link to an address whose owner asked Lumio to stop emails to it. */
@Component
public class OptOutMailer {

	private static final Logger log = LoggerFactory.getLogger(OptOutMailer.class);

	private final JavaMailSender mailSender;

	public OptOutMailer(JavaMailSender mailSender) {
		this.mailSender = mailSender;
	}

	public void sendLink(String recipient, String link) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom("no-reply@lumio.app");
		message.setTo(recipient);
		message.setSubject("Stop emails sent through Lumio");
		message.setText("""
				Someone asked Lumio to stop job-application emails to this address.

				If that was you, open this link to confirm. You can also ask us to delete what we hold about this address:
				%s

				If it wasn't you, ignore this message and nothing changes.

				Lumio helps students apply for jobs. It only uses addresses employers publish for hiring.
				""".formatted(link));
		try {
			mailSender.send(message);
		}
		catch (MailException exception) {
			// Only the exception type is logged: messages can contain addresses or links.
			log.warn("Opt-out email delivery failed ({})", exception.getClass().getSimpleName());
		}
	}
}
