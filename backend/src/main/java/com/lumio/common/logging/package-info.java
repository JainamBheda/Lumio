/**
 * Request context and structured, privacy-safe logging.
 *
 * <p>Every request gets a trace id in MDC. The JSON encoder redacts secrets and
 * personal data from formatted messages, MDC values, key/value pairs, and exception
 * details before they reach the appender.
 */
package com.lumio.common.logging;
