# Modules

Each module is a package under `com.lumio`. Product behavior stays in its owning module; authentication, profile, resume, job discovery, matching, application tracking, and draft-only outreach are implemented.

| Module | Responsibility |
| --- | --- |
| auth | Registration, email/password login, Google OIDC sign-in and account linking, and account security |
| profile | Candidate preferences |
| resume | Private resume files and extracted fields |
| company | Canonical companies associated with configured public boards |
| jobs | Permitted ATS listings, provenance, freshness, search, and saved jobs |
| matching | Deterministic eligibility and explainable compatibility estimates |
| contacts | Public hiring contacts and provenance |
| outreach | Gemini generated, editable drafts that the candidate sends manually |
| applications | Candidate-owned stages and history |
| reminders | Follow-up reminders |
| ai | Structured estimates grounded in supplied evidence |
| admin | Ingestion and source health for operators |
| common | Shared web and infrastructure types |

## Package layout

Every product module has the same skeleton:

```text
com.lumio.<module>
├── api/            REST controllers, DTOs, application services offered to other modules
├── domain/         model and business rules; pure Java where practical
└── infrastructure/ JPA repositories, external clients, and other outbound adapters
```

`package-info.java` files at each level document the boundary. Remaining placeholder modules can be implemented as their product scope is prioritized.

## Dependency rules

- API services orchestrate their module's domain rules and infrastructure adapters; the domain layer stays independent of adapters.
- `domain` does not import Spring MVC, JPA, another module, or `com.lumio.common.web`.
- A module must not import another module's `domain` or `infrastructure` package. Cross-module calls go through the other module's `api` package, expressed as an explicit application service.
- `common` never imports a product module.
- Modules may depend on `common` and on another module's `api` package when a feature requires that contract.

`ModuleArchitectureTest` enforces these rules with ArchUnit: it checks module-level cycles, internals access, domain/adapter separation, and the `common` boundary. Add a test-backed contract instead of weakening a rule when a real cross-module feature is needed.
