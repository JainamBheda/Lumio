# Application answers and the form helper

Application forms ask for the same things every time: phone number, links, notice period, expected pay. Candidates keep
their answers in Pentalamp once and reuse them.

## Saved answers

Settings, Application answers. Code: `profile/api/ApplicationAnswersService`, tables `application_answers` (the usual
questions, one row per account) and `saved_answers` (any other question, at most 100).

- Every field is optional. The candidate types each answer, or keeps one from a form by ticking it; nothing is inferred.
- What the confirmed CV says (phone, links) is offered next to an empty field with "from your CV". It is not copied until
  the candidate saves it.
- One answer per question. Two forms asking the same thing differ in case, punctuation and "required" marks, so answers are
  found by `FormQuestion.key`. "Why do you want to work at Acme?" and the same question about another employer are two
  questions.
- Refused, with a reason: questions about gender, caste, religion, marital status, disability, health, age, criminal
  records, identity documents and consent (`FormQuestion.isPrivate`). The candidate answers those on the form.
- "Countries you can work in without sponsorship" is a list the candidate writes. A country that isn't on it is an unknown,
  not a "no".
- Answers are private to the account, included in the data export, and deleted with the account. Phone numbers, pay and
  notice periods have `PiiRedactor` rules, and no log line includes an answer.

API: `GET` and `PUT /api/v1/application-answers`, `POST /api/v1/application-answers/saved` (the same question replaces its
answer), `DELETE /api/v1/application-answers/saved/{id}`.

## The browser extension

`extension/` fills an application form on Greenhouse, Lever or Ashby with those answers. LinkedIn is left out: its terms
ban extensions that automate it, and a candidate could lose their account.

What it does, in order:

1. The candidate opens a form and clicks the Pentalamp icon. Until then the extension runs nowhere: it has `activeTab`,
   no content scripts and no background page.
2. `page.js` reads the questions. They stay in the browser. Pentalamp is told only the page's address
   (`POST /api/v1/extension/form`) and answers with the candidate's own answers, their CV's name and the listing, if known.
3. `match.js` pairs questions with answers by wording, with narrow rules. The popup lists what it would fill, where each
   answer comes from (saved answers, confirmed CV, profile, account), and what it leaves to the candidate. They can change
   or untick anything. What is already on the form stays unless they tick it.
4. On "Fill", `page.js` writes the answers the way typing would, picks a choice only when one says the same, and attaches
   the CV. It has no code that submits. The CV is the uploaded file unless they choose the one ordered for this job
   ([tailored-cv.md](tailored-cv.md)), offered when Pentalamp knows the listing.
5. The candidate checks the form and submits it. If they then say so, the job goes to their tracker as applied
   (`POST /applied`); a later stage is never moved back. A listing Pentalamp doesn't have is added privately.

Rules that must hold:

- Personal, health, identity-document and consent questions are never filled, never saved, and checkboxes are never ticked.
- No guessing. A choice that only comes close, a country the candidate didn't list, or a question about work permission
  that could be read both ways is left to them. "Do you need sponsorship?" and "Can you work without sponsorship?" have
  opposite answers and separate rules.
- A current employer is offered only when the CV entry says it is still going on. Years of experience are rounded down.
- An answer typed on a form is kept only if the candidate ticks it.
- The sites act on what is filled in as if it were typed: Lever may read a CV as soon as it is attached, and Ashby may keep
  each answer. The popup says so.

### The key

Settings, Browser extension, creates a key (`plx_...`), shown once and pasted into the extension. `auth/api/ExtensionKeyService`
keeps only its SHA-256 hash, one per account. It opens `/api/v1/extension/**` and nothing else: that path has its own security
chain, which takes the key and ignores the session cookie, while the rest of the API does the reverse. It ends when the
candidate removes or replaces it, resets their password or deletes the account, or after 90 days without use. The key is in
the extension's own storage, closed to pages. `PiiRedactor` removes keys from logs.

### Running it

```bash
# .env
LUMIO_EXTENSION_ENABLED=true
```

Open `chrome://extensions`, turn on Developer mode, choose Load unpacked and pick `extension/src`. It talks to
`http://localhost:8080`.

Tests: `cd extension && npm test` for the rules; `npx playwright test e2e/extension.spec.ts` from `frontend/` runs the real
extension in Chromium against copies of the three forms in `frontend/e2e/fixtures`. Don't test by filling in employers' live
forms.

Release: `npm run build -- --api https://<api host> --app https://<site host>` writes `extension/dist`. Zip its contents and
upload them to the Chrome Web Store (a developer account is needed), then set `LUMIO_EXTENSION_STORE_URL`.

When a site changes its form, update the fixture from the new markup first, then `page.js`.
