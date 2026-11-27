package com.lumio.common.web;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ApiValidationException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.error.FieldViolation;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;

/**
 * Converts Spring and validation failures into the standard API problem response.
 *
 * <p>Only fixed titles and details are returned. Field names and constraint codes
 * are safe to share; exception messages and rejected values are not.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ProblemDetail handleBodyValidation(MethodArgumentNotValidException exception) {
		List<FieldViolation> violations = new ArrayList<>();
		for (FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
			violations.add(new FieldViolation(fieldError.getField(), constraintCode(fieldError.getCode()),
					"Invalid value."));
		}
		for (ObjectError objectError : exception.getBindingResult().getGlobalErrors()) {
			violations.add(new FieldViolation(objectError.getObjectName(), constraintCode(objectError.getCode()),
					"Invalid object."));
		}
		List<String> fields = violations.stream().map(FieldViolation::field).distinct().toList();
		log.warn("Request validation failed for {} field(s): {}", fields.size(), String.join(",", fields));
		return validationProblem(violations);
	}

	@ExceptionHandler(HandlerMethodValidationException.class)
	public ProblemDetail handleParameterValidation(HandlerMethodValidationException exception) {
		List<FieldViolation> violations = new ArrayList<>();
		for (ParameterValidationResult result : exception.getParameterValidationResults()) {
			String field = result.getMethodParameter().getParameterName();
			violations.add(new FieldViolation(field == null ? "parameter" : field,
					ErrorCodes.VALIDATION_FAILED, "Invalid value."));
		}
		return validationProblem(violations);
	}

	@ExceptionHandler(ConstraintViolationException.class)
	public ProblemDetail handleConstraintViolation(ConstraintViolationException exception) {
		List<FieldViolation> violations = new ArrayList<>();
		for (ConstraintViolation<?> violation : exception.getConstraintViolations()) {
			violations.add(new FieldViolation(violation.getPropertyPath().toString(),
					violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName(),
					"Invalid value."));
		}
		return validationProblem(violations);
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ProblemDetail handleUnreadableBody(HttpMessageNotReadableException exception) {
		return ApiProblemFactory.create(HttpStatus.BAD_REQUEST, ErrorCodes.MALFORMED_REQUEST,
				"Malformed request", "The request body is missing or cannot be read.", List.of());
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ProblemDetail handleUploadTooLarge(MaxUploadSizeExceededException exception) {
		return ApiProblemFactory.create(HttpStatus.PAYLOAD_TOO_LARGE, ErrorCodes.FILE_TOO_LARGE,
				"File too large", "The selected file exceeds the maximum upload size.", List.of());
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
		return ApiProblemFactory.create(HttpStatus.BAD_REQUEST, ErrorCodes.TYPE_MISMATCH,
				"Invalid parameter", "A path or query parameter has an invalid type.", List.of());
	}

	@ExceptionHandler(HttpRequestMethodNotSupportedException.class)
	public ProblemDetail handleMethodNotAllowed(HttpRequestMethodNotSupportedException exception) {
		return ApiProblemFactory.create(HttpStatus.METHOD_NOT_ALLOWED, ErrorCodes.METHOD_NOT_ALLOWED,
				"Method not allowed", "This method is not supported for the requested resource.", List.of());
	}

	@ExceptionHandler(NoResourceFoundException.class)
	public ProblemDetail handleNotFound(NoResourceFoundException exception) {
		return ApiProblemFactory.create(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND,
				"Not found", "The requested resource does not exist.", List.of());
	}

	@ExceptionHandler(ApiException.class)
	public ProblemDetail handleApiException(ApiException exception) {
		return ApiProblemFactory.create(HttpStatus.valueOf(exception.status()), exception.code(),
				exception.title(), exception.getMessage(), List.of());
	}

	@ExceptionHandler(ApiValidationException.class)
	public ProblemDetail handleApiValidation(ApiValidationException exception) {
		return validationProblem(exception.violations());
	}

	@ExceptionHandler(Exception.class)
	public ProblemDetail handleUnexpected(Exception exception) {
		log.error("Request failed ({})", exception.getClass().getName());
		return ApiProblemFactory.create(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCodes.UNEXPECTED_ERROR,
				"Unexpected error", "The request could not be completed.", List.of());
	}

	private static ProblemDetail validationProblem(List<FieldViolation> violations) {
		return ApiProblemFactory.create(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_FAILED,
				"Validation failed", "Request validation failed.", violations);
	}

	private static String constraintCode(String code) {
		return code == null || code.isBlank() ? "INVALID" : code;
	}

}
