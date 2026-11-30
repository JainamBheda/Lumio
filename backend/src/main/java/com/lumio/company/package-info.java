/**
 * Canonical employer records for explicitly configured public job boards.
 *
 * <p>Organized into {@code api}, {@code domain}, and {@code infrastructure} packages.
 * This module depends on {@code com.lumio.common} only. Other modules must not import
 * {@code com.lumio.company.domain} or {@code com.lumio.company.infrastructure};
 * cross-module access goes through the other module's {@code api} package.
 */
package com.lumio.company;
