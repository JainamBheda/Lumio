/**
 * Public hiring contacts and their provenance.
 *
 * <p>Organized into {@code api}, {@code domain}, and {@code infrastructure} packages.
 * This module depends on {@code com.lumio.common} only. Other modules must not import
 * {@code com.lumio.contacts.domain} or {@code com.lumio.contacts.infrastructure};
 * cross-module access goes through the other module's {@code api} package.
 */
package com.lumio.contacts;