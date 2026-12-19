# LinkedIn OpenID Connect sign-in

"Continue with LinkedIn" uses LinkedIn's self-serve product **Sign In with
LinkedIn using OpenID Connect**. It is optional and identity-only: Lumio asks
for `openid` and `email`, reads the member's LinkedIn ID and email address, and
nothing else. It does not ask for `profile`, never calls LinkedIn's job, search,
recruiter or profile APIs, and never scrapes LinkedIn. The shared sign-in and
linking machinery is described in [google-oidc.md](google-oidc.md); this page
covers what is different.

## Configuration

| Variable | Default | Purpose |
| --- | --- | --- |
| `LUMIO_LINKEDIN_CLIENT_ID` | none | Client ID from the LinkedIn app's *Auth* tab. |
| `LUMIO_LINKEDIN_CLIENT_SECRET` | none | Client secret; keep it in an untracked `.env` or a secret store. |
| `LUMIO_LINKEDIN_REDIRECT_URI` | `http://localhost:8080/login/oauth2/code/linkedin` | Callback registered on the LinkedIn app. Must match exactly; required in prod once the credentials are set. |

The credentials are also read as `LUMIO_LINKEDLN_CLIENT_ID` and
`LUMIO_LINKEDLN_CLIENT_SECRET` (a misspelling already in use) when the correct
names are not set. Don't leave the correct names present but empty: an empty
value wins.

Without both credentials LinkedIn sign-in is off: the app starts as usual and the
button returns to `/login?oidc=unavailable&provider=linkedin`. Restart the
backend after changing a value.

## LinkedIn app setup

1. Open [LinkedIn Developers](https://www.linkedin.com/developers/apps) and create
   or choose the app.
2. Under *Products*, add **Sign In with LinkedIn using OpenID Connect**. *Auth*
   should then list `openid` and `email` among the OAuth 2.0 scopes.
3. Under *Auth*, add the redirect URLs:
   - Local: `http://localhost:8080/login/oauth2/code/linkedin`
   - Production: `https://<api-host>/login/oauth2/code/linkedin`
4. Copy the client ID and secret into `.env` (local) or the secret store.

## Where LinkedIn differs from Google

`OidcClientConfig` handles each of these for LinkedIn alone:

| LinkedIn | What Lumio does |
| --- | --- |
| Rejects a token request that carries a PKCE verifier, unless LinkedIn has enabled PKCE for the app | Sends no PKCE challenge or verifier |
| Never returns the `nonce` in the ID token | Sends none. The session-bound `state`, the signature, issuer, audience and expiry are still checked, and the code is exchanged server to server with the client secret |
| Takes the client secret in the request body | Uses `client_secret_post` |
| Can leave `token_type` out of the token response | Reads it as a bearer token |
| Sends `email_verified` as text in the ID token; `email` and `email_verified` are optional | Accepts text or boolean; asks the userinfo endpoint only when the ID token lacks them, and refuses the sign-in when the email is missing or not verified |
| Documents the issuer as `https://www.linkedin.com` | Expects `https://www.linkedin.com/oauth`, as LinkedIn's [discovery document](https://www.linkedin.com/oauth/.well-known/openid-configuration) says |

## Account rules

- **Known LinkedIn member:** signs in, even if their LinkedIn email has changed.
- **New email:** gets an account without a password. The address is *not* recorded
  as proven, because LinkedIn runs no mailboxes and says this product does not
  verify identity. Admin access therefore still needs Google sign-in or a password
  reset.
- **Registered email:** never linked automatically, Gmail included. The browser
  returns to `/login?oidc=link-required&provider=linkedin`. The owner signs in and
  links LinkedIn from Settings, which needs the account password ("Forgot
  password" sets one for an account made with Google) and the same email address
  on LinkedIn.

## Troubleshooting

- "The redirect_uri does not match the registered value" on LinkedIn's page: add
  the exact `LUMIO_LINKEDIN_REDIRECT_URI` to the app's *Auth* tab.
- `unauthorized_scope_error`: the OpenID Connect product is not active on the app.
- `?oidc=failed&provider=linkedin`: the member cancelled, has no verified email on
  LinkedIn, or the token exchange failed. The backend log names the failure type
  only; `invalid_client` at LinkedIn usually means a wrong or rotated secret.
