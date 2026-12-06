# Google OpenID Connect sign-in

Google sign-in is optional and identity-only. Spring Security runs the OAuth 2.0
authorization-code flow with OpenID Connect, requesting only `openid`, `email`,
and `profile`. It does not grant access to Google APIs for jobs, contacts, or
profile data. See [the API contract](architecture/api.md) and
[the data model](architecture/data.md) for the endpoints and tables.

## Configuration

Settings live under `lumio.auth.google` in
`backend/src/main/resources/application.yml` and are overridden in
`application-prod.yml`. Copy `.env.example` to an untracked `.env` for local
work; use a deployment secret store in production. Never commit a real client
secret.

| Variable | Default | Purpose |
| --- | --- | --- |
| `LUMIO_GOOGLE_CLIENT_ID` | `local-google-client-id` (local placeholder) | OAuth client ID from Google Cloud Console; required in prod. |
| `LUMIO_GOOGLE_CLIENT_SECRET` | `local-google-client-secret` (local placeholder) | OAuth client secret; supply from a secret store in prod. |
| `LUMIO_GOOGLE_REDIRECT_URI` | `http://localhost:8080/login/oauth2/code/google` | Callback registered with Google and used by Spring Security. Must match exactly. |
| `LUMIO_GOOGLE_ISSUER` | `https://accounts.google.com` | Expected ID-token issuer. This is the only supported value. |
| `LUMIO_GOOGLE_LINK_TOKEN_MINUTES` | `10` | Lifetime of an explicit account-link token. |
| `LUMIO_AUTH_BASE_URL` | `http://localhost:3000` | Frontend origin used for post-sign-in and post-link redirects; required in prod. |

Restart the backend after changing any value. The `prod` profile requires
`LUMIO_GOOGLE_CLIENT_ID`, `LUMIO_GOOGLE_CLIENT_SECRET`,
`LUMIO_GOOGLE_REDIRECT_URI`, and `LUMIO_AUTH_BASE_URL` explicitly.

## Google Cloud Console setup

1. **Create or choose a project.** Open the
   [Google Cloud Console](https://console.cloud.google.com/), select or create
   the project that will own sign-in, and note its name. No Google API needs to
   be enabled for OIDC itself.
2. **Configure the OAuth consent screen.** Go to *APIs & Services → OAuth
   consent screen*. Choose *External* for any Google account, or *Internal*
   only for accounts in your Google Workspace. Enter an app name, user support
   email, and developer contact email. Keep the scope list to `openid`, `email`,
   and `profile`; do not add other scopes. While the app is in *Testing*, add
   each sign-in account as a test user. Publish the app when it is ready for
   general use (public apps may require Google verification).
3. **Create the OAuth client.** Go to *APIs & Services → Credentials → Create
   credentials → OAuth client ID* and select **Web application**. Give it a
   name and add the callback URLs under *Authorized redirect URIs*:
   - Local: `http://localhost:8080/login/oauth2/code/google`
   - Production: `https://<api-host>/login/oauth2/code/google` (include a
     non-standard port if the API uses one)

   Each URI must match `LUMIO_GOOGLE_REDIRECT_URI` exactly: scheme, host, port,
   and path, with no trailing slash, query string, or fragment. Authorized
   JavaScript origins are not needed for this server-side flow.
4. **Copy the credentials into the environment.** Copy the client ID and
   client secret from the Credentials page into an untracked `.env` (local) or
   a deployment secret store (production). Use placeholders in tracked files:

   ```dotenv
   LUMIO_GOOGLE_CLIENT_ID=<client-id-from-google>
   LUMIO_GOOGLE_CLIENT_SECRET=<client-secret-from-google>
   LUMIO_GOOGLE_REDIRECT_URI=http://localhost:8080/login/oauth2/code/google
   LUMIO_GOOGLE_ISSUER=https://accounts.google.com
   LUMIO_GOOGLE_LINK_TOKEN_MINUTES=10
   LUMIO_AUTH_BASE_URL=http://localhost:3000
   ```

   Never add a real secret to `.env.example`, source files, logs, or a commit.
   `.env` is ignored by Git; the `prod` profile fails fast when the required
   values are absent.

## Sign-in and linking behavior

- **Authorization code flow.** The browser starts at
  `GET /oauth2/authorization/google`; Spring Security redirects to Google,
  stores the authorization request with its `state` and PKCE challenge, and
  handles `GET /login/oauth2/code/google`. The code is exchanged for tokens at
  Google's token endpoint with client-secret authentication. Only `openid`,
  `email`, and `profile` are requested.
- **Token checks.** Spring Security validates the callback `state`, checks the
  ID-token signature against Google's JWKS, and matches the token `nonce` to
  the stored request. The application also checks issuer, audience (client
  ID), expiry, a non-blank nonce, a valid subject, a valid email, and
  `email_verified: true`. `LUMIO_GOOGLE_ISSUER` must stay
  `https://accounts.google.com`.
- **Sign-up and sign-in.** "Continue with Google" does both. A known
  `(google, sub)` identity signs in directly. An unregistered email gets a new
  account with no password and a verified address.
- **Existing email.** The Google identity is linked to that account and signed
  in when Google is authoritative for the address (`@gmail.com`, or a Workspace
  account with an `hd` claim). If the address was never verified, the stored
  password is removed and the account's sessions end, because registration does
  not prove who set it; "Forgot password" sets a new one. A verified account
  keeps its password.
- **Explicit account linking.** Other addresses, and accounts already linked to a
  different Google identity, are rejected with `ACCOUNT_LINK_REQUIRED` (a 409 at
  the account layer) and redirected to `?oidc=link-required`.
  Sign in with the password first, then
  `POST /api/v1/auth/google/link/start` with `{ "password" }` from an
  authenticated session. The backend re-checks the password, generates an
  opaque token, stores only its SHA-256 digest in `oidc_link_requests`, and
  holds the raw token in the server-side `HttpSession` — it is never returned
  in a response or URL. It expires after `LUMIO_GOOGLE_LINK_TOKEN_MINUTES`
  (default 10) and is consumed atomically once on the Google callback. The
  Google email must match the account email; then the identity is saved in
  `external_identities` and the browser is redirected to
  `/settings?oidc=linked`. Expired, consumed, or mismatched tokens fail without
  linking.
- **Failures.** Rejected attempts redirect under `LUMIO_AUTH_BASE_URL` to
  `/login?oidc=failed` or `/settings?oidc=failed`. Server logs record only a
  fixed error code or exception class; claims, tokens, email addresses, and
  the client secret are never logged.

## Troubleshooting

- `?oidc=unavailable`: the client ID or secret is still the local placeholder, so
  the app does not send the browser to Google. Set both and restart the backend.
- `redirect_uri_mismatch` from Google: the URI sent by the backend differs from
  the authorized URI. Compare `LUMIO_GOOGLE_REDIRECT_URI` with Google Cloud
  Console character by character, including scheme, host, port, and path.
- `?oidc=link-required`: an account with that email exists and could not be
  linked automatically (see above). Sign in
  with the password and use the explicit link flow; do not create a second
  account.
- `?oidc=failed` after linking: the link token was missing, expired, already
  used, or belongs to a different email. Start the link flow again.
- Invalid issuer or audience: keep `LUMIO_GOOGLE_ISSUER` at its default and use
  the client ID from the same Google Cloud project as the OAuth client.
