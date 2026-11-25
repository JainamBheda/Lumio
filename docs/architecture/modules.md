# Modules

Each module is a package under `com.lumio`. Only `common` contains code, and that code is limited to the foundation health route, error responses, and OpenAPI metadata.

| Module | Responsibility |
| --- | --- |
| auth | Registration, login, and account security |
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

Do not call across module internals. A later change should introduce explicit application services at the module boundary before features are added.
