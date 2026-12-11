package com.lumio.common.events;

/**
 * Published when an operator removes a hiring contact, so the address is suppressed everywhere and contact
 * discovery never finds it again. Carries only the {@link com.lumio.common.privacy.EmailHash} of the address.
 */
public record ContactAddressRemoved(String emailHash) { }
