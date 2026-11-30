/**
 * Permitted ATS job listings, provenance, freshness, search, and saved jobs.
 *
 * <p>Organized into {@code api}, {@code domain}, and {@code infrastructure} packages.
 * Candidate-facing services call the auth, profile, company, and matching APIs. Other modules must not import
 * {@code com.lumio.jobs.domain} or {@code com.lumio.jobs.infrastructure};
 * cross-module access goes through the other module's {@code api} package.
 */
package com.lumio.jobs;
