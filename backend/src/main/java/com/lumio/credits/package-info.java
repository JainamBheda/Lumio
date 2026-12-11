/**
 * Credits that meter paid work such as outreach drafts: a ledger, reservations and plans.
 *
 * <p>Organized into {@code api}, {@code domain}, and {@code infrastructure} packages.
 * This module depends on {@code com.lumio.common} and the {@code auth} api only. Other modules must not import
 * {@code com.lumio.credits.domain} or {@code com.lumio.credits.infrastructure};
 * cross-module access goes through {@code com.lumio.credits.api}.
 */
package com.lumio.credits;
