# Modules

Each module is a package under `com.lumio`. Product behavior stays in its owning module; identity, profile, resume, job discovery, matching, application tracking, reminders, feedback, outreach drafting and candidate-approved sending through Gmail are implemented.

| Module | Responsibility |
| --- | --- |
| auth | Registration, email/password login, Google and LinkedIn OIDC sign-in and account linking, and account security |
| profile | Candidate preferences and the matching profile (years of experience, seniority and achievements derived from confirmed resume facts, plus the candidate's changes), and saved application answers. See [autofill.md](../autofill.md) |
| credits | Credit balance, ledger and reservations (reserve, commit, release) for metered work |
| resume | Private resume files, extracted fields, and the confirmed CV ordered for one listing ([tailored-cv.md](../tailored-cv.md)) |
| company | Canonical companies, their web domain, and operator-checked public hiring contacts with evidence |
| contacts | Published-only contact search for a listing (the listing, the employer's own site, operator records), mail-domain checks, the shared suppression list and recipient opt-out. See [job-outreach.md](../job-outreach.md) |
| jobs | Permitted ATS listings, private candidate-submitted links, provenance, freshness, search, saved and hidden jobs, deterministic description analysis stored per listing, and precomputed Apply Jobs matches |
| matching | Deterministic eligibility, explainable compatibility estimates (`match-v4`) and match labels |
| outreach | Styled application emails drafted in batches in the background (published contact, grounded template or AI text, credit spent when ready, live progress over server-sent events), plus editable drafts written on request. Sends only the emails the candidate clicks Send for, through their Gmail, one at a time with limits (`EmailSendService`, `GMAIL_SEND` tasks); see [job-outreach.md](../job-outreach.md#drafting-phase-4) |
| gmail | Connecting a candidate's Gmail with the send-only permission (OAuth with PKCE, sealed tokens, revocation on disconnect and account deletion) and sending one prepared message through the Gmail API. See [gmail-sending.md](../gmail-sending.md) |
| applications | Candidate-owned stages and history |
| autofill | The browser extension's API: the candidate's own answers for the form they have open, their CV file, keeping an answer they ticked and recording an application they say they sent. It stores nothing itself; keys live in `auth`. See [autofill.md](../autofill.md) |
| alerts | New matches by email: each candidate's choice, what was sent, and the one-click stop ([job-alerts.md](../job-alerts.md)) |
| reminders | Candidate-owned in-app follow-up reminders |
| feedback | Candidate match ratings and feedback provenance |
| metrics | Candidate-private product-use totals |
| ai | Provider abstraction, consent checks, quotas, token and cost tracking |
| admin | Allowlist-protected source operations and aggregate beta metrics |
| common | Shared web and infrastructure types, matching inputs and outputs (including title aliases), cross-module events, and the background task queue (`common/tasks`: modules implement `TaskHandler`) |

## Package layout

Every product module has the same skeleton:

```text
com.lumio.<module>
├── api/            REST controllers, DTOs, application services offered to other modules
├── domain/         model and business rules; pure Java where practical
└── infrastructure/ JPA repositories, external clients, and other outbound adapters
```

`package-info.java` files at each level document the boundary. Product features use their owning module and expose cross-module behavior through API services.

## Dependency rules

- API services orchestrate their module's domain rules and infrastructure adapters; the domain layer stays independent of adapters.
- `domain` does not import Spring MVC, JPA, another module, or `com.lumio.common.web`.
- A module must not import another module's `domain` or `infrastructure` package. Cross-module calls go through the other module's `api` package, expressed as an explicit application service.
- `common` never imports a product module.
- Modules may depend on `common` and on another module's `api` package when a feature requires that contract.

`ModuleArchitectureTest` enforces these rules with ArchUnit: it checks module-level cycles, internals access, domain/adapter separation, and the `common` boundary. Add a test-backed contract instead of weakening a rule when a real cross-module feature is needed.
