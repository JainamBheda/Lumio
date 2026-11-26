package com.lumio.auth.domain;

/** Pure password rules shared by request validation and tests. */
public final class PasswordPolicy {

	public static final int MIN_LENGTH = 12;
	public static final int MAX_LENGTH = 128;

	private PasswordPolicy() {
	}

	public static boolean isValid(String password) {
		if (password == null || password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
			return false;
		}
		boolean letter = false;
		boolean digit = false;
		for (int index = 0; index < password.length(); index++) {
			char character = password.charAt(index);
			letter |= Character.isLetter(character);
			digit |= Character.isDigit(character);
		}
		return letter && digit;
	}

}
