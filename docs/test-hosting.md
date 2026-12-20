# Test hosting on Vercel and Render

Puts Pentalamp on public addresses so a few invited people can try it. It is not the launch setup; for that, see
[deployment.md](deployment.md).

| Part | Where | Cost |
| --- | --- | --- |
| Site (`frontend/`) | Vercel, free plan | $0 |
| API (`backend/`) | Render, `0.5c-512mb`, with a 1 GB disk for CV files | $7 + $0.25 a month |
| PostgreSQL 18 | Render, free for 30 days | $0, then $6 a month |

Prices were read on 2026-12-20; Render shows the total before you confirm.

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
   | `LUMIO_JOB_APPROVED_PROVIDERS` | The job board platforms you approve, as in your `.env`. Empty imports no jobs |
   | `LUMIO_SMTP_HOST`, `LUMIO_SMTP_USERNAME`, `LUMIO_SMTP_PASSWORD` | Your email provider's. Empty: password resets don't arrive |

   When it is live, copy its address (`https://pentalamp-api.onrender.com`, or similar if the name was taken).
3. **Vercel:** Add New > Project, import the repository, set **Root Directory** to `frontend`, and add two environment
   variables: `LUMIO_API_PROXY_ORIGIN` (the API's address from step 2) and `NEXT_PUBLIC_CONTACT_EMAIL` (the address shown on
   the privacy and terms pages). Deploy. Both are read when the site is built, so redeploy after changing one.
4. **If Vercel gave you another address**, change `LUMIO_APP_ORIGIN` in Render to it.
5. **Google Cloud Console**, on the same client: add `<site>/login/oauth2/code/google` and `<site>/api/v1/gmail/callback` to
   the authorized redirect URIs. Add everyone who will connect Gmail under Audience > Test users.

## Check after deploying

- `<site>/api/v1/health` answers.
- Create an account, upload a CV, then use Manual Deploy > Restart in Render and download the CV again. If the upload fails,
  the API can't write to the disk: the container runs as user 10001, and Render doesn't document who owns a new disk.
- Upload a CV over 4.5 MB. Vercel documents that limit for its functions, not for calls it passes on.
- Sign in with Google, connect Gmail, and send one email to your own address.

## Limits

- **Write only to your own addresses.** The free database is deleted with its opt-out list, so someone who asked not to be
  emailed could be emailed again.
- Render closes the free database after 30 days and deletes it 14 days later. Change its plan to `0.1c-256mb` to keep it.
- Everyone is signed out when the API restarts or is deployed: sessions are in memory.
- Sign-in attempt limits are shared by all visitors, because every request reaches the API from Vercel. `render.yaml`
  raises them for that reason; don't copy those values to production.
- Only the site's main address can sign in. Vercel's preview addresses can't.
- Render's free API plan is not usable here. In a local test with its limits (0.1 CPU, 512 MB), waking took 7 minutes 13
  seconds; it sleeps after 15 idle minutes, and Vercel gives up on a passed-on request after 2. With the paid plan's limits
  the API started in about a minute and used at most 328 MB during the browser tests.
