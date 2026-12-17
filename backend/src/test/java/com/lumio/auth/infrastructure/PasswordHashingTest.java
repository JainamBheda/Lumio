package com.lumio.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class PasswordHashingTest {

	private final PasswordHashing hashing = new PasswordHashing();

	@Test
	void newHashesUseTheCurrentCostAndAreKept() {
		String hash = hashing.encode("StudentPass123");

		assertThat(hash).startsWith("$2a$11$");
		assertThat(hashing.matches("StudentPass123", hash)).isTrue();
		assertThat(hashing.upgradeEncoding(hash)).isFalse();
	}

	@Test
	void hashesAtAnotherCostStillVerifyAndAreRemade() {
		String older = new BCryptPasswordEncoder(12).encode("StudentPass123");
		String cheaper = new BCryptPasswordEncoder(10).encode("StudentPass123");

		assertThat(hashing.matches("StudentPass123", older)).isTrue();
		assertThat(hashing.matches("WrongPass12345", older)).isFalse();
		assertThat(hashing.upgradeEncoding(older)).isTrue();
		assertThat(hashing.upgradeEncoding(cheaper)).isTrue();
	}

	@Test
	void anythingThatIsNotABcryptHashIsLeftAlone() {
		// Accounts that sign in only with Google have no password; their empty hash never matches.
		assertThat(hashing.upgradeEncoding("")).isFalse();
		assertThat(hashing.upgradeEncoding(null)).isFalse();
		assertThat(hashing.upgradeEncoding("not-a-hash")).isFalse();
		assertThat(hashing.matches("StudentPass123", "")).isFalse();
	}

}
