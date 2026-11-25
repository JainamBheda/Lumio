package com.lumio.common.error;

/**
 * One request validation problem.
 *
 * @param field   property or parameter name, never user-supplied free text
 * @param code    stable constraint or error code
 * @param message fixed client-safe explanation
 */
public record FieldViolation(String field, String code, String message) {
}
