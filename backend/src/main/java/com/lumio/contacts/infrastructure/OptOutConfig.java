package com.lumio.contacts.infrastructure;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.lumio.contacts.domain.OptOutTokens;

/**
 * The key that signs opt-out links, from {@code LUMIO_OPT_OUT_SECRET} (at least 32 characters). Production requires
 * it. Without it in development a random key is used, so links stop working when the backend restarts.
 */
@Configuration
public class OptOutConfig {

	private static final Logger log = LoggerFactory.getLogger(OptOutConfig.class);

	@Bean
	public OptOutTokens optOutTokens(@Value("${lumio.contacts.opt-out-secret:}") String secret) {
		if (secret == null || secret.isBlank()) {
			log.warn("LUMIO_OPT_OUT_SECRET is not set; opt-out links will stop working when the backend restarts");
			byte[] key = new byte[32];
			new SecureRandom().nextBytes(key);
			return new OptOutTokens(key);
		}
		byte[] key = secret.strip().getBytes(StandardCharsets.UTF_8);
		if (key.length < 32) throw new IllegalStateException("LUMIO_OPT_OUT_SECRET must be at least 32 characters");
		return new OptOutTokens(key);
	}
}
