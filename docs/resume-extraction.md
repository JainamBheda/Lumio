# Resume extraction and candidate review

Lumio keeps the uploaded file, deterministic extraction, candidate edits, and confirmed profile facts in separate stores. PDFBox/Apache POI text extraction feeds the rule-based parser. Extraction data is stored in `resume_extractions`; candidate edits are kept in `review_data`; only explicit confirmation promotes those values to `candidate_profiles.verified_resume_facts`. Replacing or deleting the active resume removes its extraction record through the active-source foreign key. Confirmed profile facts remain in the profile until replaced by a later confirmation or profile deletion.

## Schema and parser

The API and stored extraction use `ResumeExtractionSchema.VERSION` (`1.0.0`). `extractedData` retains extracted and normalized values, original text, source section, evidence snippet, method, confidence, and validation status. Candidate values are a separate `reviewData` object. Dates use `YYYY`, `YYYY-MM`, or a month and year string; `Present` is used only when printed in the source. Missing values remain null or empty collections. Confidence describes parsing reliability, not whether a candidate claim is true.

Parsing is deterministic and conservative. It reads:

- Contact details: name, the job title printed under the name, email, phone, city, and profile links. Links without `https://` are completed.
- Summary: the text under a Summary, Profile, Objective or About heading.
- Education: one entry per qualification across several lines, with degree, specialization, institution, dates, grade (CGPA or percentage) and honours.
- Experience: `Company | Title  dates`, `Title at Company`, or the title on the line below, with bullets that wrap over lines. Documents that draw bullets as shapes are read by sentence.
- Projects: titles, technologies, and GitHub or demo links.
- Skills: every item listed in the skills section, plus known technologies named in experience, projects and certifications.
- Certification and achievement entries.

PDF and DOCX links that are hidden behind a label such as "GitHub" are written into the extracted text so they can be read. Evidence is copied from a line in that text; a value that wraps cites its first line. Unusual layouts (for example multi-column pages) may still need candidate edits. OCR and semantic interpretation are not included.

A draft the candidate has never saved (`PENDING_REVIEW` or `NEEDS_MANUAL_REVIEW`) is parsed again from the stored text when the review is opened, so parser improvements reach it. Saved and confirmed reviews are never changed this way. Links that were hidden in a file uploaded before link extraction existed need the file to be uploaded again.

## Onboarding auto-fill

The first onboarding step can upload a resume (on selection, with no separate submit) and fill the empty fields: name, graduation year, degree, field of study, institution and location from the highest qualification, plus a suggested target role from the latest job title. Nothing already typed is replaced, other job preferences are never filled, and the values are saved only when the candidate continues. Experience, projects and skills still need confirmation in the resume review before matching uses them.

## Authenticated API

All routes use the existing session authentication and CSRF protections. They always resolve the current resume from the authenticated account; clients cannot select another user's resume ID.

| Method and path | Purpose |
| --- | --- |
| `POST /api/v1/resume/me/extraction` | Start extraction or return the existing result for the active resume; an unsaved draft is brought up to date. |
| `GET /api/v1/resume/me/extraction` | Read extraction, evidence, and review status. |
| `PUT /api/v1/resume/me/extraction/review` | Save candidate values using `{ "reviewData": { ... } }`; parser output and evidence remain unchanged. |
| `POST /api/v1/resume/me/extraction/confirm` | Confirm the saved review and promote it to verified facts; repeated confirmation returns the existing result. |
| `PUT /api/v1/resume/me/extraction/confirmed` | Correct details that are already confirmed and confirm them again in one transaction; `409` before the first confirmation. A refused correction changes nothing. |
| `GET /api/v1/resume/me/extraction/suggestions` | Wording fixes for the saved details (`section`, `index`, `field`, `item`, `before`, `after`, `reasons`). Changes nothing. |
| `GET /api/v1/profile/me/resume-facts` | Read candidate-confirmed resume facts only. |

Review statuses are `PENDING_REVIEW`, `IN_REVIEW`, `NEEDS_MANUAL_REVIEW`, and `CONFIRMED`. Review input is bounded and server-validated for size, email, URL, and date formats. A confirmed review changes only through a correction or after being reopened. An extraction with unreadable or empty text is returned in manual-review state so a candidate may fill it in.

## The resume page

`/resume` (`components/resume/resume-workspace.tsx`) shows the file and its tools on top, one card per section on the left, and a preview on the right. `/resume/review` redirects to it.

- **Cards** show what was read. The pencil opens a form that names the line each value was read from and marks the ones to check. Saving one card saves only that card. Before the first confirmation this saves the draft; afterwards it is a correction, which matching uses at once.
- **Preview** draws the PDF in the browser with pdf.js (`pdf-pages.tsx`), so the file goes nowhere else. Original is the uploaded file; a Word file can't be drawn and says so. Designed is built from confirmed details only.
- **Enhance** lists the fixes from `resume/domain/CvPolisher`: wordy openers, spelling of technology names, mixed dates and full stops, repeats. The rules are fixed, no AI is used, and they never add a fact, number or skill. Each is applied only if the candidate leaves it ticked and the text hasn't changed.
- **Design** and **Download** are described in [tailored-cv.md](tailored-cv.md#the-whole-cv-in-a-design). Emails always attach the uploaded file.

## Future AI integration

No AI implementation is registered and the application setting `lumio.resume.ai.enabled` defaults to false. The `AIProvider` boundary requires a candidate consent timestamp and explicit data-terms and privacy-review approval in its request contract. Any provider implementation must enforce those gates, add bounded timeouts/retries and typed error handling, avoid logging resume text, and remain opt-in. Deterministic parsing does not depend on AI.
