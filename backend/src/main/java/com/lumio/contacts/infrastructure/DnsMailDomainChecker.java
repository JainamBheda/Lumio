package com.lumio.contacts.infrastructure;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Hashtable;

import javax.naming.NameNotFoundException;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;

import org.springframework.stereotype.Component;

import com.lumio.contacts.domain.MailDomainChecker;

/**
 * Asks DNS whether a domain receives mail, through the JDK's DNS provider (no extra dependency). It only reads
 * public DNS records; it never connects to a mail server.
 */
@Component
public class DnsMailDomainChecker implements MailDomainChecker {

	@Override
	public Boolean acceptsMail(String domain) {
		Hashtable<String, String> env = new Hashtable<>();
		env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
		env.put("com.sun.jndi.dns.timeout.initial", "2000");
		env.put("com.sun.jndi.dns.timeout.retries", "1");
		DirContext context = null;
		try {
			context = new InitialDirContext(env);
			Attributes attributes = context.getAttributes(domain, new String[] {"MX"});
			Attribute mx = attributes.get("MX");
			if (mx != null && mx.size() > 0) {
				// RFC 7505: a single "0 ." record says the domain accepts no mail.
				if (mx.size() == 1 && String.valueOf(mx.get(0)).strip().matches("0\\s+\\.?")) return false;
				return true;
			}
			// No MX: mail goes to the domain's own address record, if it has one (RFC 5321 section 5.1).
			return addressRecord(domain);
		}
		catch (NameNotFoundException exception) {
			return false;
		}
		catch (NamingException | RuntimeException exception) {
			return null;
		}
		finally {
			if (context != null) {
				try {
					context.close();
				}
				catch (NamingException ignored) {
					// Nothing to release.
				}
			}
		}
	}

	private static Boolean addressRecord(String domain) {
		try {
			return InetAddress.getAllByName(domain).length > 0;
		}
		catch (UnknownHostException exception) {
			return false;
		}
	}
}
