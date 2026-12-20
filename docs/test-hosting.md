# Free test hosting on Vercel and Render

Puts Pentalamp on public addresses so a few invited people can try it, for $0. It is not the launch setup; for that, see
[deployment.md](deployment.md).

| Part | Where | Cost |
| --- | --- | --- |
| Site (`frontend/`) | Vercel, free plan | $0 |
| API (`backend/`) | Render, free plan | $0 |
| PostgreSQL 18 | Render, free plan | $0 for 30 days, then closed |
| Keeping the API awake | cron-job.org | $0 |

Plans and limits were read on 2026-12-20. Don't add a card to Render: without one it suspends a service that goes over a
limit instead of charging for it.

## How it fits together

The browser only ever talks to the site. The site passes `/api`, `/oauth2` and `/login/oauth2` on to the API
(`LUMIO_API_PROXY_ORIGIN`, `frontend/lib/api-proxy.ts`). Without that, `vercel.app` and `onrender.com` would be two
different sites, and browsers don't send the `SameSite=Lax` session cookie between them.

`render.yaml` at the repo root describes the API and its database. It asks for the secrets it needs, makes the Gmail token
key and the opt-out secret itself, and builds every address from one value, `LUMIO_APP_ORIGIN`.

## Steps

1. **Push `main` to GitHub.** Both services build from it.
2. **Render:** New > Blueprint, choose the repository, and fill in:

   | Value | What to enter |
   | --- | --- |
   | `LUMIO_APP_ORIGIN` | `https://pentalamp.vercel.app` for now, with no slash at the end; corrected in step 4 |
   | `LUMIO_GOOGLE_CLIENT_ID`, `LUMIO_GOOGLE_CLIENT_SECRET` | From your `.env` |
   | `LUMIO_ADMIN_EMAILS` | Your address |
   | `LUMIO_JOB_APPROVED_PROVIDERS` | One job board platform you approve, to start with. Empty imports no jobs |
   | `LUMIO_SMTP_HOST`, `LUMIO_SMTP_USERNAME`, `LUMIO_SMTP_PASSWORD` | Leave empty, or use an email provider that offers port 2525. Empty: password resets don't arrive |

   The first start takes about 4 minutes after the build. When it is live, copy its address
   (`https://pentalamp-api.onrender.com`, or similar if the name was taken).
3. **Vercel:** Add New > Project, import the repository, set **Root Directory** to `frontend`, and add two environment
   variables: `LUMIO_API_PROXY_ORIGIN` (the API's address from step 2) and `NEXT_PUBLIC_CONTACT_EMAIL` (the address shown on
   the privacy and terms pages). Deploy. Both are read when the site is built, so redeploy after changing one.
4. **If Vercel gave you another address**, change `LUMIO_APP_ORIGIN` in Render to it.
5. **cron-job.org:** create a job that opens `<API address>/api/v1/health` every 10 minutes, so the API doesn't sleep.
6. **Google Cloud Console**, on the same client: add `<site>/login/oauth2/code/google` and `<site>/api/v1/gmail/callback` to
   the authorized redirect URIs. Add everyone who will connect Gmail under Audience > Test users.

## Check after deploying

- `<site>/api/v1/health` answers.
- Create an account and upload a CV, also one over 4.5 MB. Vercel documents that limit for its functions, not for calls it
  passes on.
- Sign in with Google, connect Gmail, and send one email to your own address.

## What to expect

Measured on a PC held to the free plans' limits (0.1 CPU, 512 MB), with no job listings; Render itself may differ.

| | Time |
| --- | --- |
| Opening a page | 0.1 to 2 seconds, up to 4 the first time after a restart |
| Signing in | 4 to 6 seconds |
| Creating an account | 10 seconds, 22 just after a restart |
| Uploading a CV | 1 second, 22 for the first after a restart |
| Waking or restarting | 2 minutes 46 seconds |

## Limits

- **Write only to your own addresses.** The database is deleted with its opt-out list, so someone who asked not to be
  emailed could be emailed again.
- Render closes the database after 30 days and deletes it 14 days later, with every account in it. To keep it, change its
  plan to `0.1c-256mb` ($6 a month) before then.
- CV files are lost whenever the API restarts or is deployed, and everyone is signed out. Details read from a CV stay.
  Emails with a lost CV are held back until it is uploaded again.
- 750 free hours a month cover one API running all the time, not two.
- Render may restart a free service at any time, and may suspend one that calls other sites a lot. Job imports do that, so
  approve few platforms.
- Sign-in attempt limits are shared by all visitors, because every request reaches the API from Vercel. `render.yaml`
  raises them for that reason; don't copy those values to production.
- Only the site's main address can sign in. Vercel's preview addresses can't.

## Moving to a paid API

Set `plan: 0.5c-512mb` in `render.yaml` ($7 a month) and drop the cron-job.org job. To keep CV files, add a disk
($0.25 per GB a month) to the service:

```yaml
    disk:
      name: pentalamp-files
      mountPath: /app/var
      sizeGB: 1
```

The container runs as user 10001 and Render doesn't document who owns a new disk, so check that a CV uploads and survives
a restart.
