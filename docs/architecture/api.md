# API

Base path: `/api/v1`. OpenAPI: `/api/v1/openapi`. Swagger UI: `/api/v1/docs`.

## Foundation route

| Method | Path | Response |
| --- | --- | --- |
| GET | `/api/v1/health` | `{ "status": "up", "service": "lumio-backend", "version": "v1" }` |

Process probes stay on Spring Boot Actuator at `GET /actuator/health`. Details are never exposed. Every response carries `X-Request-Id`; the same value appears in logs and in the error response as `traceId`.

## Standard error response

All handled failures return `application/problem+json` (RFC 9457) with the same fields:

```json
{
  "type": "https://lumio.app/errors/validation-failed",
  "title": "Validation failed",
  "status": 400,
  "detail": "Request validation failed.",
  "instance": "/api/v1/profile",
  "code": "VALIDATION_FAILED",
  "traceId": "0f8fad5b-d9cb-469f-a165-70867728950e",
  "violations": [
    { "field": "email", "code": "Email", "message": "Invalid value." }
  ]
}
```

- `code` is stable and machine-readable. Values live in `common.error.ErrorCodes`.
- `detail` is a fixed client-safe sentence. Exception messages, rejected values, stack traces, and secrets are never echoed.
- `violations` is present only for validation failures. `field` is a property or parameter name; `code` is a constraint name; `message` is fixed.
- Unhandled exceptions return status 500, code `UNEXPECTED_ERROR`, and detail `The request could not be completed.` The server log records the exception type only.

Handled cases: request body validation, method-parameter validation, constraint violations, malformed JSON, type mismatch, unsupported method, and missing resources. Modules signal expected failures by throwing `common.error.ApiException` with a status, code, title, and fixed client-safe detail.

## Request validation conventions

- Validate every inbound request on the server. Never trust the frontend or a client.
- Use Jakarta Bean Validation annotations on request DTOs: `@NotBlank` for required text, `@Email` for addresses, `@Size` for bounded text, `@NotNull` for required values.
- Annotate controller parameters with `@Valid` (or `@Validated` for path/query parameters) and keep DTOs in the owning module's `api` package.
- Keep messages fixed and generic. Do not put rejected values in annotation messages; the shared handler does not echo them anyway.
- Apply product rules (ownership, eligibility, stage transitions) in the module's `domain`, not only in annotations.
- Private data endpoints must enforce ownership in the service and repository query.

## OpenAPI

The shared `OpenApiConfig` defines module tags and a reusable `ApiError` schema. Controllers use `@Tag`, `@Operation`, and `@ApiResponse` to describe routes. Product routes stay under `/api/v1`.
