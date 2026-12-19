# Sending from Gmail

Lumio can send the outreach emails a candidate approves from the candidate's own Gmail, so replies go straight to them.
It is off until the founder switches it on (`LUMIO_GMAIL_ENABLED=true`).

## The rules

- **Send-only.** Lumio asks Google for `https://www.googleapis.com/auth/gmail.send` plus the `openid email` identity
  scopes, which tell Lumio which address the candidate connected. Lumio can't read, search, label, delete or change
  mail. Any grant that comes back with another scope is refused and revoked at once. Adding a read or modify scope needs
  the founder's approval first.
- **Only on a click.** An email enters the queue only when the candidate clicks Send for it, or confirms "Send all
  ready" after seeing every recipient. Nothing is sent on a schedule the candidate didn't start, follow-ups included.
- **The CV goes as approved.** The confirmation names the CV file. If it is missing, too large, replaced or unreadable,
  the email is held back rather than sent without it or with another one.
- **Throttled.** One email at a time per candidate, a random 45–150 seconds apart, at most 20 in any 24 hours. At most 3
  emails to one address from all candidates together in 7 days. All configurable (below).
- **Checked right before sending.** The suppression list, the per-address limit, and whether the draft still exists
  and is unchanged are checked again just before each email goes. An address that opts out while its email waits is
  never sent to.
- **Never sent twice by accident.** A send is claimed in the database before Gmail is called. If Lumio can't tell
  whether Gmail accepted it (a timeout or a 5xx), the email is not retried; it returns to the candidate's drafts with a
  note to check their Sent folder.
- **Stops on any problem.** Any Gmail error pauses that candidate's queue with a reason (below). The candidate resumes
  it from the outreach page; clicking Send also resumes it.
- **Unsubscribe in every email.** The footer links to the opt-out page, and the headers carry RFC 8058 one-click
  unsubscribe (`List-Unsubscribe` and `List-Unsubscribe-Post`) pointing at `POST /api/v1/opt-out/one-click`, so mail
  providers can show their own unsubscribe button. That endpoint is public, needs no CSRF token (mail providers post
  to it without cookies) and works only with a signed token.
- **Bounces are reported by hand.** With send-only access Lumio can't see bounce messages. "Mark as bounced" on a sent
  email stops that candidate's sends to the address; when 2 different candidates report the same address, it goes on
  the shared suppression list for everyone. (One report isn't enough, so one person can't block an address for all.)

## Setting it up (founder)

In [Google Cloud Console](https://console.cloud.google.com/), on the project that holds Lumio's Google sign-in client
(`LUMIO_GOOGLE_CLIENT_ID`, see [google-oidc.md](google-oidc.md)):

1. **APIs & Services → Library**: enable the **Gmail API**.
2. **Google Auth Platform → Data access** (the OAuth consent screen): add the scope `.../auth/gmail.send`. It is a
   *sensitive* scope (not restricted), so public use needs Google's verification, but not a security assessment.
3. **Clients → your web client → Authorized redirect URIs**: add the callback, for example
   `http://localhost:8080/api/v1/gmail/callback` locally and `https://api.<your-domain>/api/v1/gmail/callback` in
   production. It must match `LUMIO_GMAIL_REDIRECT_URI` exactly.
4. **Audience**: while the app is in *Testing*, add each Gmail address that will connect as a test user (up to 100).
   Google expires test users' refresh tokens after 7 days, so they will be asked to reconnect weekly until the app is
   verified.
5. **Before public launch**: submit for verification. Google asks for a privacy policy and homepage on a verified
   domain, a short demo video of the consent flow and of sending, and why `gmail.send` is needed.

Then set, in `.env` (never in `.env.example` or the repo):

| Setting | What |
| --- | --- |
| `LUMIO_GMAIL_ENABLED` | `true` to offer Gmail sending |
| `LUMIO_GMAIL_REDIRECT_URI` | The callback registered in step 3 |
| `LUMIO_TOKEN_ENCRYPTION_KEY` | Base64 of 32 random bytes: `openssl rand -base64 32`. Required when sending is on; the backend won't start without it |
| `LUMIO_TOKEN_ENCRYPTION_OLD_KEYS` | Earlier keys, comma-separated, while rotating (below) |
| `LUMIO_PUBLIC_API_URL` | The backend's public HTTPS address, for the one-click unsubscribe link in email headers |
| `LUMIO_SEND_DAILY_LIMIT` | Emails per candidate in any 24 hours (20) |
| `LUMIO_SEND_MIN_SPACING_SECONDS`, `LUMIO_SEND_MAX_SPACING_SECONDS` | The random gap after each email (45, 150) |
| `LUMIO_SEND_RECIPIENT_LIMIT`, `LUMIO_SEND_RECIPIENT_WINDOW_DAYS` | Emails to one address from everyone, per window (3 per 7 days) |
| `LUMIO_SEND_BOUNCE_REPORTS_TO_SUPPRESS` | Different candidates who must report a bounce before an address is suppressed for all (2) |
| `LUMIO_SEND_SWEEP_DELAY_MS` | How often queues held by the daily limit are checked (60000) |

## Tokens

- Refresh and access tokens are stored only sealed: AES-256-GCM with a random nonce, as
  `gt1.<keyId>.<base64url(nonce‖ciphertext)>`, with the user id and token kind as associated data, so a sealed token
  can't be moved to another account or swapped between kinds. `keyId` is the first 6 bytes of the key's SHA-256.
- Access tokens are refreshed a minute before they expire. A `401` from Gmail refreshes once and retries once. Google
  refusing the refresh token (`invalid_grant`: revoked, password changed, test-user expiry) marks the connection
  `RECONNECT` and pauses the queue.
- Disconnecting deletes the row and revokes the grant at Google. Deleting the account does the same after the
  deletion commits (`AccountDeleting` event). The account export lists the connected address, scopes and dates, never
  the tokens.
- Google OAuth tokens and sealed tokens are redacted from logs (`PiiRedactor`).

### Rotating the key

1. Generate a new key. Set it as `LUMIO_TOKEN_ENCRYPTION_KEY` and move the old one into
   `LUMIO_TOKEN_ENCRYPTION_OLD_KEYS`. Restart.
2. Each connection is sealed again with the new key the next time it is used.
3. When `SELECT count(*) FROM gmail_connections WHERE key_id <> '<new key id>'` is zero (or after those candidates
   have been asked to reconnect), remove the old key.

Losing every key only means candidates must reconnect; no mail is at risk.

## Pauses

| Code | Why | What the candidate does |
| --- | --- | --- |
| `GMAIL_NOT_CONNECTED` | No Gmail connection | Connect in Settings, then resume |
| `GMAIL_RECONNECT` | Google no longer accepts the connection | Reconnect in Settings, then resume |
| `GMAIL_RATE_LIMITED` | Gmail said to slow down (`429`, or a `403` limit reason) | Wait, then resume |
| `GMAIL_UNREACHABLE` | Lumio couldn't reach Google (nothing was sent) | Resume to try again |
| `CV_UNREADABLE` | Lumio couldn't read the CV to attach (nothing was sent) | Resume to try again; if it keeps happening, cancel the email and upload the CV again |
| `GMAIL_REFUSED` | Gmail refused the message (`400` and similar); the draft is back with a note | Check it, then resume |
| `SEND_UNCONFIRMED` | Lumio couldn't tell whether the last email went out; the draft is back with a note and is never resent on its own | Check the Gmail Sent folder, then resume |

## How it fits

- `gmail/api/GmailConnections` runs the connect flow (state and PKCE verifier in the session, 10 minutes), checks the
  grant and the ID token (issuer, audience, expiry, verified email; received straight from Google's token endpoint over
  TLS, so its signature isn't checked, per OpenID Connect Core 3.1.3.7), stores sealed tokens and sends one prepared
  message. `gmail/infrastructure/GoogleClient` talks to Google with `java.net.http`; no Google SDK.
- `outreach/api/EmailSendService` owns the queue (`email_sends`, `email_send_queues`) and the `GMAIL_SEND` task, keyed
  by candidate, which sends one email per run and schedules the next.
- `outreach/domain/OutgoingEmail` builds the MIME message (`multipart/alternative`, the plain text and an HTML part
  Lumio builds from escaped text, never from model output) with the one-click headers; a CV goes beside it in a
  `multipart/mixed`.
- A follow-up is sent with the first email's `threadId`, which `gmail.send` allows; no read scope is needed. See
  [job-outreach.md](job-outreach.md#follow-ups).
- Drafts move `READY → SENDING → SENT` (or back to `READY` when cancelled or handed back). `sent_via` records whether
  Lumio sent it (`GMAIL`) or the candidate marked it sent (`MANUAL`).
- Queue changes reach the outreach page as `queue` events on the outreach stream.

Tests: `TokenCipherTest`, `GmailGrantTest`, `SendPolicyTest`, `OutgoingEmailTest`, `DraftLifecycleTest`, and
`GmailSendIT` (connect, scope refusal, sending, refresh, pauses, unknown outcomes, limits, suppression, bounces,
cancel, revoke on disconnect and account deletion, one-click unsubscribe) against a local stub of Google's endpoints.
