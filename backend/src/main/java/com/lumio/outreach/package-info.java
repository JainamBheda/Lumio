/**
 * Candidate-owned, consent-gated Gemini drafts; Lumio never sends messages.
 *
 * <p>Organized into {@code api}, {@code domain}, and {@code infrastructure} packages.
 * This module uses the auth, job, profile, and AI provider APIs. Other modules must not import
 * {@code com.lumio.outreach.domain} or {@code com.lumio.outreach.infrastructure};
 * cross-module access goes through the other module's {@code api} package.
 */
package com.lumio.outreach;
