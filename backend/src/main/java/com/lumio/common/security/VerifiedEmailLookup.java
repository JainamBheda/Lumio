package com.lumio.common.security;

/** Whether ownership of an account's email address has been proven. Implemented by auth. */
public interface VerifiedEmailLookup {

	boolean isVerified(String email);

}
