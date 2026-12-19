# Security review

Reviewed 2026-12-04 by reading the code and adding automated checks. This is not a penetration test.

## Fixed in this review or the batches before it

| Finding | Fix | Check |
| --- | --- | --- |
| Unverified accounts could sign in; admin address could be claimed; verification link could activate a stranger's password | Later changed on 2026-12-05: sign-up verification removed at the founder's request. Admin access still requires a proven address; unverified password accounts can now sign in (accepted risk) | `AuthFlowIntegrationIT` |
| Password reset left sessions open | Sessions revoked | `AuthFlowIntegrationIT` |
| A private import could absorb a public listing | Private jobs excluded from deduplication | `JobIngestionFlowIT` |
| Any signed-in user could read `/actuator/metrics` | Only health is exposed | `OwnershipAndPrivacyIT` |
| Failed AI calls were not counted, so spend was unbounded | Usage reserved before each call, in its own transaction | `OutreachSafetyIT` |
| Auth rate-limit counters were never pruned; behind a proxy all clients shared one address | Pruned; forwarded client address used in `prod` | Code |
| No limit on imported jobs or reports | 200 imports per account; daily report limits | Code |
| No browser security headers | Added in `next.config.ts` | Code |
| Critical advisory in a build dependency | Updated; `npm audit` reports none | CI |
| No account export or deletion | Added | `OwnershipAndPrivacyIT` |

## Checked and found acceptable

- **Ownership:** another account receives 404 for each job, application, reminder, draft and readiness id tried (`OwnershipAndPrivacyIT`). Resume and profile routes take no id: they use the session.
- **CSRF:** state-changing routes need the token. **CORS:** an explicit origin list on `/api/v1/**`.
- **OIDC:** state, nonce, PKCE, issuer, audience, signature and expiry; merge by email only for addresses Google runs, dropping unverified passwords. LinkedIn supports neither nonce nor PKCE, so its sign-in relies on the session-bound state and the other checks, never merges by email and never counts as proof of an address.
- **Uploads:** type, signature and structure checks, size and zip limits, hardened XML parsing, server-made keys.
- **SSRF:** imported and contact URLs are never fetched. Provider hosts come from configuration; board identifiers are encoded.
- **XSS:** React escaping; listing text is rendered as text; links must be http or https.
- **Prompt injection:** job text is marked as data, only listed facts are sent, and output is rejected if it adds skills, figures, contacts or relationships. Pattern rules cannot catch every false claim, so drafts stay editable and are never sent.
- **Secrets:** only `.env.example` files are tracked.

## Open risks

- No malware scanner for uploads.
- No script content security policy (needs per-request nonces).
- Sessions, rate limits and session revocation live in one process; a second instance needs a shared store.
- Registration sends mail to any address within the rate limit.
- Contact and draft guards are heuristics.
- Account deletion does not reach existing backups until they expire.
- No Java dependency scan in CI.
- No independent penetration test.
