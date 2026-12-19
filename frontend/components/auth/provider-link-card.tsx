"use client";

import { useState, type FormEvent } from "react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { oidcAuthorizationUrl, startOidcLink, type OidcProvider } from "@/lib/auth-api";
import { validateCurrentPassword } from "@/lib/auth-validation";
import { OIDC_PROVIDER_NAMES, oidcLinkErrorMessage } from "@/lib/oidc";

const WHAT_TO_APPROVE: Readonly<Record<OidcProvider, string>> = {
  google:
    "Confirm your password, then approve the Google account you want to use. Accounts are never merged automatically.",
  linkedin:
    "Confirm your password, then approve the LinkedIn account you want to use. Its primary email must be the one you use here. Pentalamp gets your email address, never your LinkedIn profile or connections.",
};

/** Explicitly links a verified Google or LinkedIn identity to the signed-in account. */
export function ProviderLinkCard({ provider }: { provider: OidcProvider }) {
  const name = OIDC_PROVIDER_NAMES[provider];
  const inputId = `${provider}-link-password`;
  const [password, setPassword] = useState("");
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();

    const submittedPassword = password;
    const validationError = validateCurrentPassword(submittedPassword);
    setPassword("");
    setFieldError(validationError ?? null);
    setErrorMessage(null);

    if (validationError) {
      return;
    }

    setPending(true);
    try {
      await startOidcLink(provider, submittedPassword);
      // Full-page navigation: the backend owns the redirect to the provider.
      window.location.assign(oidcAuthorizationUrl(provider));
    } catch (error: unknown) {
      setErrorMessage(oidcLinkErrorMessage(provider, error));
      setPending(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Link {name}</CardTitle>
        <CardDescription>{WHAT_TO_APPROVE[provider]}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        {errorMessage ? (
          <Alert variant="destructive" aria-live="assertive">
            <AlertTitle>Unable to link {name}</AlertTitle>
            <AlertDescription>{errorMessage}</AlertDescription>
          </Alert>
        ) : null}

        <form onSubmit={handleSubmit} noValidate className="space-y-3">
          <div className="space-y-1.5">
            <Label htmlFor={inputId}>Current password</Label>
            <Input
              id={inputId}
              name="password"
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              aria-invalid={Boolean(fieldError)}
              aria-describedby={fieldError ? `${inputId}-error` : undefined}
              disabled={pending}
              required
            />
            {fieldError ? (
              <p
                id={`${inputId}-error`}
                className="text-xs text-destructive"
              >
                {fieldError}
              </p>
            ) : null}
          </div>

          <Button type="submit" variant="outline" disabled={pending}>
            {pending ? `Opening ${name}...` : `Link with ${name}`}
          </Button>
        </form>

        <p className="text-xs text-muted-foreground">
          You will leave this page to approve access with {name}, then return
          here to finish linking.
        </p>
      </CardContent>
    </Card>
  );
}
