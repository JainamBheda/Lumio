# Frontend shell

The frontend is a Next.js 16 App Router application using TypeScript, Tailwind
CSS 4, and shadcn/ui primitives. It provides the responsive shell and real
email/password identity forms, candidate onboarding, private resume management, source-backed job discovery, application tracking, and outreach the candidate approves and sends from their own Gmail.

## Routes

| Route | Purpose |
| --- | --- |
| `/` | Responsive marketing page |
| `/dashboard` | Workspace overview placeholder |
| `/jobs` | Apply Jobs: precomputed matches with Matches, Saved and Hidden tabs (`?tab=saved`), filters (including "Has a hiring email"), Draft email (or Open email) on each card where the employer has an address, with the style picker, and the getting-started checklist |
| `/jobs/search` | Search every listing, with filters, source provenance, freshness and match details; add a job found elsewhere |
| `/jobs/saved` | Redirects to `/jobs?tab=saved` |
| `/jobs/[id]` | One listing with its fit overview and the confirmed CV ordered for it (`#tailored-cv`: what changed, preview, PDF or Word) |
| `/resume` | Resume workspace: a card per section with its own edit form, a preview of the uploaded PDF or the designed version, Enhance, Design, Replace, Download and Delete; below it the matching profile editor and resume readiness. `/resume/review` redirects here |
| `/applications` | Candidate-owned application stages and history |
| `/outreach` | Styled emails with filter chips (`?filter=READY`, `NEEDS_YOU`, `IN_PROGRESS`, `SENT`, `CLOSED`; `?draft=<id>` scrolls to and outlines one email), live progress and the send queue from `GET /api/v1/outreach/stream` (`EventSource` with credentials, `lib/outreach-api.ts`), the address and where it was published, edit, rewrite, copy, open in the mail app, mark as sent; with Gmail connected, "Send from Gmail" (confirmation naming both addresses), "Send all ready (N)" (a sheet listing every recipient and the daily limit), cancel while waiting, resume a paused queue, and mark a sent email as bounced; older draft types under "Write something else" |
| `/settings` | Sections `#profile`, `#email`, `#alerts` and `#account` (`SectionTabs`; a card's own `#` opens the section it is in). Profile link, application answers (`#application-answers`), the browser extension's key (`#extension`, shown only while it is switched on), plan and credits (`#plan`), email style, connected inbox (`#inbox`: connect, reconnect or disconnect Gmail; the result of Google's consent page arrives as `?gmail=`), Google and LinkedIn linking, reminders, account data |
| `/register` | Create an account and sign in |
| `/login` | Start a server-side session |
| `/forgot-password` | Request reset instructions |
| `/reset-password` | Choose a new password from an email link |
| `/admin` | Operators only, in sections named by the `#`: `#overview` (what needs doing, job supply), `#jobs` (add employers, approve them, sync), `#review` (duplicates, reports), `#contacts`, `#usage` |
| `/opt-out` | Public, no account: someone who received email through Lumio stops it and can delete what Lumio holds. Takes `?t=` from the email's link, or emails a link to the address. Not indexed, no referrer |
| `/job-alerts/stop` | Public page the stop link in every job alert opens (`?t=` token); stops only when the button is pressed |

The signed-out account pages share `components/auth/auth-shell.tsx`: a card on
phones, and from 768px wide a brand panel on the left with the form on the right.

## Brand and colors

The product name people see is Pentalamp; Lumio stays the internal name in code, packages and API identifiers. The
palette is black and white with three accents, amber, pumpkin orange and salmon, and lives only in `app/globals.css`:

- Pumpkin (`--primary`, `--brand`) is the main action and where the person is. Use one solid pumpkin button per card or
  panel, and `outline` or `ghost` for the rest. Amber highlights and marks what needs attention; salmon is the soft third.
- Text on an accent is black, never white. On light surfaces accents are fills, lines and marks, not text colors; links
  use `link-brand` (ink with a pumpkin underline).
- Red (`destructive`) is kept for errors and deleting. Don't use raw Tailwind colors or add other hues.
- Add the `dark` class to a panel to make it black inside the light theme (the sidebar, Get started, the landing page
  hero). `ember` and `ember-soft` add the glow behind the brand, `lift` the hover state for cards that lead somewhere.
- `components/common/brand-mark.tsx` is the logo. `tests/theme.test.ts` fails when a color drops below 4.5:1 contrast.

The workspace routes live in `frontend/app/(app)`. The route group shares one
sidebar/topbar layout and does not add a URL segment.

## Auth client

`lib/auth-api.ts` calls the backend through `NEXT_PUBLIC_API_BASE_URL` (default
`http://localhost:8080`) with `credentials: "include"`. It fetches the CSRF
token once per page load from `GET /api/v1/auth/csrf`, caches the in-flight
request, and sends `X-CSRF-TOKEN` on subsequent POSTs. Problem responses are
mapped to fixed field errors and messages by `lib/auth-validation.ts`; rejected
values are never rendered back to the user. Forms show pending, error, and
success states, and the topbar offers logout for an authenticated session.

`lib/api-client.ts` is the shared JSON client for the other `lib/*-api.ts` modules: session cookie, no caching, the CSRF token on every non-GET request, and an `ApiError` carrying the HTTP status, problem `code` and invalid fields. A success with no body (204, or 202 from the opt-out link request) returns `undefined`. The credit balance is loaded once into a shared store (`creditStore` in `lib/credits-api.ts`) that the sidebar, top bar and Settings read; call `creditStore.refresh()` after anything that spends credits.

`lib/resume-api.ts` uses the current session and CSRF token for private file operations. The manager validates filename, MIME type, and size in the browser, then the backend parses the actual document structure. Download streams through the authenticated API rather than an object-store URL. The page reports when malware scanning is not configured.

## Loading

- The workspace shell (sidebar, top bar) renders at once. `ProfileOnboardingGate` wraps only the page: the page
  mounts hidden while the profile is checked, so its own requests run alongside the check rather than after it.
  A page that writes on mount (resume review starts an extraction) waits for `useProfileChecked()` first.
- `lib/page-cache.ts` keeps the last copy of what a page loaded, in this tab's memory only, so returning to a page shows
  it at once while a fresh copy loads (`useCached`; Apply Jobs and job search read the cache themselves). It is never
  written to browser storage and is cleared on sign-in.
- `SectionTabs` loads a section when it is first opened and keeps what was typed in it.
- `useAdminAccess` reads `sharedSession()` from `lib/auth-api.ts`: components that mount together share one
  `/auth/me` request. Nothing is kept once it settles, so a later sign-in never sees an earlier account's answer.
- The sign-in and sign-up forms fetch the CSRF token and prefetch their destination while the form is filled in.
  A successful sign-in or sign-up calls `creditStore.reset()` and `draftStore.reset()`, since another account may have
  used the tab.
  Sign-up goes straight to `/onboarding`.
- The dashboard loads its sections independently and shows each as soon as it arrives. Its best matches are the
  first five of the precomputed Apply Jobs list (`lib/dashboard.ts`).
- Outreach keeps its emails in `lib/outreach-store.ts`, shared with Apply Jobs, which adds the ones it just queued so
  the page opens on them. The list is the page's first request. Opening the style picker starts the address search
  (`prepareDrafts`) for listings without a known address.

## Design system

- Typography: Geist Sans for body/headings, Geist Mono for code. Fonts are
  mapped through `--font-sans`, `--font-heading`, and `--font-mono`.
- Spacing: `--page-gutter`, `--content-width`, `--section-space`, and
  `--sidebar-width` drive the shared `layout-container` utility and app shell.
- Colors: shadcn/ui CSS-variable tokens are extended with `--brand`,
  `--success`, `--warning`, and `--info`; dark mode uses the same token names.
- Controls: buttons, inputs, labels, textareas, selects, switches, checkboxes,
  cards, tables, badges, and toasts come from `components/ui`.
- States: `components/common` provides page headers, development notices,
  empty tables, loading skeletons, error panels, retry buttons, and not-found
  panels.

## Data and placeholder policy

The app does not ship sample jobs, employers, contacts, salaries, achievements,
application records, or outreach messages. Listings appear only after permitted
boards are configured or a candidate adds a public URL. A candidate-added
listing stays private to that account, and Lumio does not fetch the supplied URL.
Resume content and reminders remain account private. Contact details are only
addresses an employer published (with a link to where) or records an
administrator checked; the UI never calls an address verified. The `seed`
backend profile adds demo employers on `.example` domains for development only.
Settings controls demonstrate UI patterns only; the theme control is local and
no preference is persisted.

## Verification

From `frontend/`:

```bash
npm test
npm run lint
npx tsc --noEmit
npm run build
```
