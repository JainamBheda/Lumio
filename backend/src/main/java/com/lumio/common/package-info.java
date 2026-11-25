/**
 * Shared kernel for the modular monolith.
 *
 * <p>{@code common} holds cross-cutting web and infrastructure code only: API error
 * contracts, request context, logging, and OpenAPI metadata. It never holds product
 * data and never imports a product module. Product modules may depend on this package.
 */
package com.lumio.common;
