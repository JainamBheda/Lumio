# Modules

Each module is a package under `com.lumio`. Product behavior is not implemented yet, but the package boundaries are reserved so features have an obvious home.

| Module | Responsibility |
| --- | --- |
| auth | Registration, email/password login, Google OIDC sign-in and account linking, and account security |
| profile | Candidate preferences |
| resume | Private resume files and extracted fields |
| company | Employers from permitted sources |
| jobs | Listings, provenance, and freshness |
| matching | Hard eligibility separate from the compatibility score |
| contacts | Public hiring contacts and provenance |
| outreach | Drafts the candidate sends manually |
| applications | Application stages owned by the candidate |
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

`package-info.java` files at each level document the boundary. The directories are intentionally empty of product code until features land.

## Dependency rules

- Dependency direction is `api`/`infrastructure` → `domain` → `common`. Nothing points back up.
- `domain` does not import Spring MVC, JPA, another module, or `com.lumio.common.web`.
- A module must not import another module's `domain` or `infrastructure` package. Cross-module calls go through the other module's `api` package, expressed as an explicit application service.
- `common` never imports a product module.
- Modules may depend on `common` only.

`ModuleArchitectureTest` enforces these rules with ArchUnit: it checks module-level cycles, internals access, domain/adapter separation, and the `common` boundary. Add a test-backed contract instead of weakening a rule when a real cross-module feature is needed.
