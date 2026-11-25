/**
 * Candidate-owned follow-up reminders.
 *
 * <p>Organized into {@code api}, {@code domain}, and {@code infrastructure} packages.
 * This module depends on {@code com.lumio.common} only. Other modules must not import
 * {@code com.lumio.reminders.domain} or {@code com.lumio.reminders.infrastructure};
 * cross-module access goes through the other module's {@code api} package.
 */
package com.lumio.reminders;