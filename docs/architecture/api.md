# API

Base path: `/api/v1`.

The foundation exposes one application route:

| Method | Path | Response |
| --- | --- | --- |
| GET | `/api/v1/health` | `{ "status": "up" }` |

Documentation:

| Path | Purpose |
| --- | --- |
| `/api/v1/openapi` | OpenAPI document |
| `/api/v1/docs` | Swagger UI |

Process probes stay on Spring Boot Actuator:

| Method | Path |
| --- | --- |
| GET | `/actuator/health` |

Unexpected server errors return `application/problem+json` with a fixed detail string. The response does not include the exception message.

No product resource is exposed. Later routes stay under `/api/v1` and must enforce ownership on private data.
