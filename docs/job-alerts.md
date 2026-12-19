# Job alerts by email

Candidates can have new matches emailed to them every morning or every Monday morning. Alerts are off until the candidate
turns them on in Settings. Code: the `alerts` module.

## Turning it on for a server

1. Set the SMTP values (`LUMIO_SMTP_*`) and `LUMIO_ALERTS_FROM` to a sender your SMTP provider lets you use. The domain
   needs SPF and DKIM records for it, or the emails land in spam.
2. Check `LUMIO_AUTH_BASE_URL` (links in the email) and `LUMIO_PUBLIC_API_URL` (the one-click stop link). The production
   compose file sets both from `APP_HOST` and `API_HOST`.
3. Set `LUMIO_ALERTS_ENABLED=true` and restart.

While it is off, the Settings card is hidden and nothing is sent. In development the emails go to Mailpit
(http://localhost:8025). To see one without waiting for the morning, turn alerts on in Settings, set `next_at` in
`job_alerts` to a past time, and wait for the next poll (`LUMIO_ALERTS_POLL_MS`, five minutes).

## Who gets one

- Only an account whose address is proven (`users.email_verified_at`: Google sign-in or a password reset by email). The
  address is checked again before each email.
- Only when there is something new. A morning with no new matches sends nothing.

## What is in it

Up to ten listings, best match first, with a count of the rest. A listing is included when it is:

- a Strong or Good match, at the level the Matches list shows this candidate (fresher-friendly for students and freshers);
- first seen by Lumio since the last email. The first email looks back 7 days; later ones look back one extra day, for a job
  sync that finished late, and never more than 14 days;
- posted in the last 30 days and still open;
- not saved, hidden, tracked, added by the candidate, or sent before.

Each listing shows its place, kind of work, posting date, why it fits and what it asks for that the candidate doesn't have.
Job feeds are credited with a link, as their terms ask. Nothing is written by AI.

The email has a plain text and an HTML part with the same words. It has no pictures, tracking pixels or tracked links, so
Lumio doesn't know whether it was opened.

## Sending

`JobAlertSchedule` looks every five minutes for rows of `job_alerts` whose `next_at` has passed and queues one `JOB_ALERT`
task per candidate. The time is 8:00 in India. A backend that was off in the morning sends once when it is back.

The task brings the matches up to date, then in one transaction picks the listings, records them in `job_alert_items` and
moves `next_at` on. Only then does it send the email. So two workers can't send the same alert, and a crash can lose one
email but never repeat one. If the SMTP server refuses the email, the listings are put back and it is tried again an hour
later. After five refusals in a row they wait for the next regular email. `job_alert_items` rows are deleted after 30 days.

## Stopping

Every email carries a link with a random token that can only turn that account's alerts off:

- the mail app's own unsubscribe button (`List-Unsubscribe` and `List-Unsubscribe-Post`, RFC 8058) posts to
  `/api/v1/job-alerts/one-click?t=…`, which needs no sign-in and no CSRF token;
- the link in the text opens `/job-alerts/stop?t=…`, a page with one button. Opening a link changes nothing by itself,
  because mail scanners open links.

The token stays the same when alerts are turned off and on, so links in old emails keep working.

## Data

`job_alerts` (choice, token, times) and `job_alert_items` (which listing was sent when) are part of the account export,
without the token, and are deleted with the account. Logs carry only the type of a delivery error.

## WhatsApp

Not built. Sending on WhatsApp needs a Meta business account and a paid provider, and templates approved by Meta.
