# Logging

Logs are one JSON object per line on stdout, written by `StructuredJsonEncoder`. Stable fields make aggregation straightforward:

| Field | Source |
| --- | --- |
| `timestamp` | event instant |
| `level`, `logger`, `thread` | SLF4J event |
| `message` | formatted message after redaction |
| `traceId`, `http.method`, `http.path` | request MDC |
| `mdc` | remaining request-scoped MDC values, redacted |
| `kvp` | SLF4J key/value pairs, redacted |
| `exception` | exception type, redacted message, redacted stack trace |

`RequestContextFilter` runs before controllers, accepts a safe inbound `X-Request-Id` (or generates one), echoes it in the response, and clears MDC in a `finally` block. The query string is never placed in MDC.

## Privacy rules

- Never log raw resume text, credentials, tokens, full request bodies, or private profile content.
- `PiiRedactor` is a safety net for emails, Indian mobile numbers, JWTs, secret assignments (`password`, `token`, `api_key`, `authorization`, `bearer`), resume assignments, and control characters.
- Redaction applies to messages, MDC values, key/value pairs, and exception details before serialization.
- Add an explicit rule to `PiiRedactor` and a test whenever a new class of sensitive data is introduced.
- Global error responses contain fixed detail text only; no exception message is returned to the client.

`PiiRedactorTest`, `StructuredJsonEncoderTest`, and `RequestContextFilterTest` cover these guarantees.
