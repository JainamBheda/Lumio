/**
 * Candidate-owned application stages and history.
 *
 * <p>Organized into {@code api}, {@code domain}, and {@code infrastructure} packages.
 * This module uses the auth and jobs APIs. Other modules must not import
 * {@code com.lumio.applications.domain} or {@code com.lumio.applications.infrastructure};
 * cross-module access goes through the other module's {@code api} package.
 */
package com.lumio.applications;
