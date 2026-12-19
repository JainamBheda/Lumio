/**
 * Candidate-owned, consent-gated drafts, and sending the ones the candidate approves from their own Gmail. Nothing is
 * sent without the candidate clicking Send.
 *
 * <p>Organized into {@code api}, {@code domain}, and {@code infrastructure} packages.
 * This module uses the auth, job, profile, resume, applications, contacts, credits, gmail and AI provider APIs. Other modules must not import
 * {@code com.lumio.outreach.domain} or {@code com.lumio.outreach.infrastructure};
 * cross-module access goes through the other module's {@code api} package.
 */
package com.lumio.outreach;
