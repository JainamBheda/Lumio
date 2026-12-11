package com.lumio.contacts.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.lumio.common.privacy.EmailHash;

class OptOutTokensTest {

	private final OptOutTokens tokens = new OptOutTokens("a-test-key-that-is-at-least-32-bytes".getBytes(StandardCharsets.UTF_8));

	@Test
	void aTokenNamesOnlyTheAddressItWasIssuedFor() {
		String hash = EmailHash.of("Asha.Rao@Northwind.example");
		String token = tokens.issue(hash);

		assertThat(token).matches("o1\\.[A-Za-z0-9_-]{43}\\.[A-Za-z0-9_-]{43}");
		assertThat(token).doesNotContain("asha").doesNotContain("northwind");
		assertThat(tokens.verify(token)).contains(hash);
		assertThat(tokens.issue(hash)).isEqualTo(token);
	}

	@Test
	void refusesChangedForgedAndMalformedTokens() {
		String token = tokens.issue(EmailHash.of("jobs@acme.example"));
		String otherHash = tokens.issue(EmailHash.of("hr@acme.example")).split("\\.")[1];
		String[] parts = token.split("\\.");

		// Another address's hash with this signature.
		assertThat(tokens.verify("o1." + otherHash + "." + parts[2])).isEmpty();
		// A signature made with another key.
		OptOutTokens other = new OptOutTokens("another-key-that-is-at-least-32-bytes".getBytes(StandardCharsets.UTF_8));
		assertThat(tokens.verify(other.issue(EmailHash.of("jobs@acme.example")))).isEmpty();
		assertThat(tokens.verify(null)).isEmpty();
		assertThat(tokens.verify("")).isEmpty();
		assertThat(tokens.verify(token + "x")).isEmpty();
		assertThat(tokens.verify("o2." + parts[1] + "." + parts[2])).isEmpty();
	}

	@Test
	void needsAKeyOfAtLeast32Bytes() {
		assertThatThrownBy(() -> new OptOutTokens("short".getBytes(StandardCharsets.UTF_8)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new OptOutTokens(null)).isInstanceOf(IllegalArgumentException.class);
	}
}
