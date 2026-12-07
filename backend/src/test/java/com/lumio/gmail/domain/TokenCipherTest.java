package com.lumio.gmail.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;

class TokenCipherTest {

	private static final byte[] OLD = key(1);
	private static final byte[] NEW = key(2);

	@Test
	void sealedTokensOpenOnlyForTheirOwnAccountAndKind() {
		TokenCipher cipher = new TokenCipher(NEW, List.of());
		String sealed = cipher.seal("1//refresh-token", "gmail:a:refresh");

		assertThat(sealed).startsWith("gt1." + cipher.currentKeyId() + ".").doesNotContain("refresh-token");
		assertThat(cipher.open(sealed, "gmail:a:refresh")).isEqualTo("1//refresh-token");
		assertThat(cipher.seal("1//refresh-token", "gmail:a:refresh")).as("a fresh nonce each time").isNotEqualTo(sealed);
		assertThatThrownBy(() -> cipher.open(sealed, "gmail:b:refresh")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> cipher.open(sealed, "gmail:a:access")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void anAlteredOrForeignValueDoesNotOpen() {
		TokenCipher cipher = new TokenCipher(NEW, List.of());
		String sealed = cipher.seal("token", "c");
		char last = sealed.charAt(sealed.length() - 1);
		String altered = sealed.substring(0, sealed.length() - 1) + (last == 'A' ? 'B' : 'A');

		assertThatThrownBy(() -> cipher.open(altered, "c")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> cipher.open("plain-token", "c")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> cipher.open(null, "c")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new TokenCipher(OLD, List.of()).open(sealed, "c")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void anOldKeyStillOpensWhatItSealedWhileNewValuesUseTheCurrentKey() {
		String before = new TokenCipher(OLD, List.of()).seal("token", "c");
		TokenCipher rotated = new TokenCipher(NEW, List.of(OLD));

		assertThat(rotated.open(before, "c")).isEqualTo("token");
		assertThat(rotated.current(before)).isFalse();
		String after = rotated.seal("token", "c");
		assertThat(rotated.current(after)).isTrue();
		assertThat(new TokenCipher(NEW, List.of()).open(after, "c")).isEqualTo("token");
		assertThat(TokenCipher.keyId(NEW)).hasSize(12).isNotEqualTo(TokenCipher.keyId(OLD));
	}

	@Test
	void keysMustBeThirtyTwoBytesOfBase64() {
		String encoded = Base64.getEncoder().encodeToString(NEW);
		assertThat(TokenCipher.parseKey(" " + encoded + " ")).isEqualTo(NEW);
		assertThat(TokenCipher.parseKey(Base64.getUrlEncoder().encodeToString(NEW))).isEqualTo(NEW);
		assertThatThrownBy(() -> TokenCipher.parseKey(Base64.getEncoder().encodeToString(new byte[16])))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TokenCipher.parseKey("not base64 at all!")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> TokenCipher.parseKey("")).isInstanceOf(IllegalArgumentException.class);
	}

	private static byte[] key(int seed) {
		byte[] key = new byte[32];
		for (int i = 0; i < key.length; i++) key[i] = (byte) (seed * 31 + i);
		return key;
	}
}
