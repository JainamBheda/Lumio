package com.lumio.common.events;

/**
 * An address was added to the suppression list. Modules that keep a copy of addresses stop using it; with
 * {@code erase}, the person also asked for what Lumio holds about the address to be deleted. Carries only the
 * SHA-256 of the address ({@link com.lumio.common.privacy.EmailHash}).
 */
public record AddressSuppressed(String emailHash, boolean erase) { }
