package com.lumio.common.web;

/**
 * Lightweight application health response.
 *
 * @param status  always {@code up} when this route responds
 * @param service service identifier
 * @param version API version
 */
public record HealthView(String status, String service, String version) {
}
