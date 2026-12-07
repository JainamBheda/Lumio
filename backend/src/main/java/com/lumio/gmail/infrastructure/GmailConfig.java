package com.lumio.gmail.infrastructure;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.lumio.gmail.api.GmailProperties;
import com.lumio.gmail.domain.TokenCipher;

/**
 * The key ring that seals stored Gmail tokens. With sending switched on, {@code LUMIO_TOKEN_ENCRYPTION_KEY} is
 * required and startup fails without it, so tokens are never stored under a key that is lost on restart.
 */
@Configuration
@EnableConfigurationProperties(GmailProperties.class)
public class GmailConfig {

	@Bean
	public TokenCipher gmailTokenCipher(GmailProperties properties) {
		if (properties.tokenEncryptionKey().isEmpty()) {
			if (properties.enabled()) {
				throw new IllegalStateException("LUMIO_TOKEN_ENCRYPTION_KEY is required when LUMIO_GMAIL_ENABLED is true");
			}
			// Switched off: nothing can be connected, so a throwaway key never seals anything that is kept.
			byte[] key = new byte[32];
			new SecureRandom().nextBytes(key);
			return new TokenCipher(key, List.of());
		}
		List<byte[]> old = new ArrayList<>();
		for (String part : properties.oldTokenEncryptionKeys().split(",")) {
			if (!part.isBlank()) old.add(TokenCipher.parseKey(part));
		}
		return new TokenCipher(TokenCipher.parseKey(properties.tokenEncryptionKey()), old);
	}
}
