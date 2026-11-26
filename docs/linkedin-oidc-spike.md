# LinkedIn OpenID Connect sign-in spike

**Status: disabled; approval and credentials not verified.** This is a bounded
readiness spike, not a working LinkedIn authentication integration. No
LinkedIn credentials or evidence of product approval were supplied, and this
workspace cannot inspect the app's LinkedIn Developer Portal. Email/password
and Google sign-in remain available.

## Eligibility and product access

LinkedIn documents the self-serve product **Sign In with LinkedIn using OpenID
Connect**. An app must request this product in *Developer Portal → My Apps →
<app> → Products*. LinkedIn says the OIDC permissions are provisioned through
that product; the app's *Auth* tab shows the scopes currently allowed. Public
documentation establishes that the product exists, but does not establish that
this specific Lumio app is eligible, approved, or provisioned. Confirm those
facts in the app's portal before implementation.

Official documentation:

- [Sign In with LinkedIn using OpenID Connect](https://learn.microsoft.com/en-us/linkedin/consumer/integrations/self-serve/sign-in-with-linkedin-v2)
- [LinkedIn 3-legged OAuth authorization code flow](https://learn.microsoft.com/en-us/linkedin/shared/authentication/authorization-code-flow)

## Minimum requested permissions

For the eventual login flow, request only:

- `openid` — required for OIDC and an ID token containing the stable `sub` identifier.
- `email` — needed to associate a LinkedIn identity with Lumio's email-based accounts.

Do not request `profile`: the current login flow needs only `sub` and email, not
the name, headline, or photo claims. Do not request legacy scopes such as
`r_liteprofile` or `r_emailaddress`, social posting scopes, or any job,
member-search, recruiter, or other LinkedIn API permissions. Do not call
LinkedIn search, recruiter, or profile APIs and do not scrape LinkedIn.

LinkedIn documents `email` and `email_verified` as optional claims. A future
implementation must reject sign-in when email is absent, malformed, or not
verified; it must not use an unverified address to auto-link or create an
account. Validate ID-token signature and the `iss`, `aud`, `exp`, and `nonce`
claims using the issuer metadata/JWKS. LinkedIn says this OIDC product does not
verify a person's real-world identity; do not describe it as identity proofing.

## Developer setup gate

Before implementing or enabling sign-in:

1. In LinkedIn Developer Portal, select or create the Lumio app and confirm its
   company page, privacy policy URL, and app details are complete.
2. Under *Products*, request **Sign In with LinkedIn using OpenID Connect**.
   Wait for approval and confirm `openid` and `email` appear as allowed scopes
   in the *Auth* tab. Do not assume approval from the public product listing.
3. From the *Auth* tab, obtain the client ID and client secret. Store them in a
   deployment secret manager or an untracked local environment file; never put
   a real secret in source control or a `NEXT_PUBLIC_*` variable.
4. Register the exact server callback URI in LinkedIn. For the planned Spring
   Security route it would be
   `https://<api-host>/login/oauth2/code/linkedin` (local development:
   `http://localhost:8080/login/oauth2/code/linkedin`). Confirm this callback
   against the eventual backend configuration before registering it.
5. Implement the authorization-code callback, token validation, session
   establishment, account creation/linking, and safe failure handling on the
   server. Use LinkedIn's OIDC discovery document at
   `https://www.linkedin.com/oauth/.well-known/openid-configuration` for
   provider endpoints and signing keys. Keep state and nonce validation enabled.
6. Only after the server flow is complete, credentials are installed, and the
   app's approved scopes are confirmed should a follow-up change enable the
   sign-in control.

## Current feature flag and disabled state

`NEXT_PUBLIC_LINKEDIN_OIDC_ENABLED=false` is the default in `.env.example`.
The login page displays a disabled LinkedIn button and directs users to email
or Google sign-in. Setting the flag to `true` only changes the disabled-state
message; it does not enable an incomplete or unapproved provider flow. Leave it
false until the setup and implementation gates above are satisfied. The
existing email/password and Google login paths are unchanged.

## Scope boundary

This spike makes no LinkedIn network calls, stores no LinkedIn data, adds no
provider credentials, and does not implement LinkedIn OAuth callbacks. The
only product surface added is the fail-closed disabled-state placeholder and
this setup record.
