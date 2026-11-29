# Resume extraction and candidate review

Lumio keeps the uploaded file, deterministic extraction, candidate edits, and confirmed profile facts in separate stores. PDFBox/Apache POI text extraction feeds the rule-based parser. Extraction data is stored in `resume_extractions`; candidate edits are kept in `review_data`; only explicit confirmation promotes those values to `candidate_profiles.verified_resume_facts`. Replacing or deleting the active resume removes its extraction record through the active-source foreign key. Confirmed profile facts remain in the profile until replaced by a later confirmation or profile deletion.

## Schema and parser

The API and stored extraction use `ResumeExtractionSchema.VERSION` (`1.0.0`). `extractedData` retains extracted and normalized values, original text, source section, evidence snippet, method, confidence, and validation status. Candidate values are a separate `reviewData` object. Dates use `YYYY`, `YYYY-MM`, or a month and year string; `Present` is used only when printed in the source. Missing values remain null or empty collections. Confidence describes parsing reliability, not whether a candidate claim is true.

Parsing is deterministic and conservative: it recognizes common section headings, email/phone/URL patterns, common degrees and grades, `designation at company` experience headings, bullets, a bounded skills dictionary, project headings, and certification/achievement list entries. Evidence is copied from a line in the extracted resume text. Layouts that do not match these patterns may produce incomplete data and require candidate edits. OCR and semantic interpretation are not included.

## Authenticated API

All routes use the existing session authentication and CSRF protections. They always resolve the current resume from the authenticated account; clients cannot select another user's resume ID.

| Method and path | Purpose |
| --- | --- |
| `POST /api/v1/resume/me/extraction` | Start extraction or return the existing result for the active resume (idempotent). |
| `GET /api/v1/resume/me/extraction` | Read extraction, evidence, and review status. |
| `PUT /api/v1/resume/me/extraction/review` | Save candidate values using `{ "reviewData": { ... } }`; parser output and evidence remain unchanged. |
| `POST /api/v1/resume/me/extraction/confirm` | Confirm the saved review and promote it to verified facts; repeated confirmation returns the existing result. |
| `GET /api/v1/profile/me/resume-facts` | Read candidate-confirmed resume facts only. |

Review statuses are `PENDING_REVIEW`, `IN_REVIEW`, `NEEDS_MANUAL_REVIEW`, and `CONFIRMED`. Review input is bounded and server-validated for size, email, URL, and date formats. Confirmed reviews are immutable. An extraction with unreadable or empty text is returned in manual-review state so a candidate may fill it in.

## Future AI integration

No AI implementation is registered and the application setting `lumio.resume.ai.enabled` defaults to false. The `AIProvider` boundary requires a candidate consent timestamp and explicit data-terms and privacy-review approval in its request contract. Any provider implementation must enforce those gates, add bounded timeouts/retries and typed error handling, avoid logging resume text, and remain opt-in. Deterministic parsing does not depend on AI.
