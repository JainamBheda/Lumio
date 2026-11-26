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
import { googleAuthorizationUrl, startGoogleLink } from "@/lib/auth-api";
import { validateCurrentPassword } from "@/lib/auth-validation";
import { googleLinkErrorMessage } from "@/lib/google-oidc";

/** Explicitly links a verified Google identity to the signed-in account. */
export function GoogleLinkCard() {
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
      await startGoogleLink(submittedPassword);
      // Full-page navigation: the backend owns the redirect to Google.
      window.location.assign(googleAuthorizationUrl());
    } catch (error: unknown) {
      setErrorMessage(googleLinkErrorMessage(error));
      setPending(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Link Google</CardTitle>
        <CardDescription>
          Confirm your password, then approve the Google account you want to
          use. Accounts are never merged automatically.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        {errorMessage ? (
          <Alert variant="destructive" aria-live="assertive">
            <AlertTitle>Unable to link Google</AlertTitle>
            <AlertDescription>{errorMessage}</AlertDescription>
          </Alert>
        ) : null}

        <form onSubmit={handleSubmit} noValidate className="space-y-3">
          <div className="space-y-1.5">
            <Label htmlFor="google-link-password">Current password</Label>
            <Input
              id="google-link-password"
              name="password"
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              aria-invalid={Boolean(fieldError)}
              aria-describedby={fieldError ? "google-link-password-error" : undefined}
              disabled={pending}
              required
            />
            {fieldError ? (
              <p
                id="google-link-password-error"
                className="text-xs text-destructive"
              >
                {fieldError}
              </p>
            ) : null}
          </div>

          <Button type="submit" variant="outline" disabled={pending}>
            {pending ? "Opening Google..." : "Link with Google"}
          </Button>
        </form>

        <p className="text-xs text-muted-foreground">
          You will leave this page to approve access with Google, then return
          here to finish linking.
        </p>
      </CardContent>
    </Card>
  );
}
