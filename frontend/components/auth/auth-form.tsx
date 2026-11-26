"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button, buttonVariants } from "@/components/ui/button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import {
  AuthApiError,
  confirmPasswordReset,
  googleAuthorizationUrl,
  login,
  register,
  requestPasswordReset,
  requestVerification,
  verifyEmail,
} from "@/lib/auth-api";
import {
  type AuthFieldErrors,
  type AuthFieldName,
  mapProblemToFormErrors,
  validateEmail,
  validatePassword,
  validateToken,
} from "@/lib/auth-validation";

export type AuthFormVariant =
  | "register"
  | "login"
  | "request-verification"
  | "verify-email"
  | "request-reset"
  | "confirm-reset";

type AuthValues = {
  email: string;
  password: string;
  token: string;
};

type SuccessLink = {
  href: string;
  label: string;
};

type VariantConfig = {
  title: string;
  description: string;
  fields: readonly AuthFieldName[];
  submitLabel: string;
  successMessage: string;
  links: readonly SuccessLink[];
  redirectTo?: string;
  submit: (values: AuthValues) => Promise<unknown>;
};

const NETWORK_ERROR = "We couldn't reach the service. Please try again.";
const PASSWORD_REQUIRED = "Enter your password.";

const variants: Record<AuthFormVariant, VariantConfig> = {
  register: {
    title: "Create an account",
    description: "Start with your email address and a strong password.",
    fields: ["email", "password"],
    submitLabel: "Create account",
    successMessage:
      "If that address can be used, check your inbox for a verification link.",
    links: [
      { href: "/login", label: "Sign in" },
      { href: "/verify-email", label: "Verify email" },
    ],
    submit: ({ email, password }) => register(email, password),
  },
  login: {
    title: "Sign in",
    description: "Use your verified email address and password.",
    fields: ["email", "password"],
    submitLabel: "Sign in",
    successMessage: "Signed in. Taking you to the workspace...",
    links: [
      { href: "/register", label: "Create an account" },
      { href: "/forgot-password", label: "Forgot password?" },
    ],
    redirectTo: "/dashboard",
    submit: ({ email, password }) => login(email, password),
  },
  "request-verification": {
    title: "Resend verification email",
    description: "We'll send a fresh link if the address has an account.",
    fields: ["email"],
    submitLabel: "Send verification link",
    successMessage:
      "If that address has an account, a verification link is on its way.",
    links: [{ href: "/login", label: "Back to sign in" }],
    submit: ({ email }) => requestVerification(email),
  },
  "verify-email": {
    title: "Verify email",
    description: "Enter the token from your verification link.",
    fields: ["token"],
    submitLabel: "Verify email",
    successMessage: "Your email is verified. You can sign in now.",
    links: [
      { href: "/login", label: "Sign in" },
      { href: "/verify-email", label: "Request another link" },
    ],
    submit: ({ token }) => verifyEmail(token),
  },
  "request-reset": {
    title: "Reset your password",
    description: "We'll email a reset link if the address has an account.",
    fields: ["email"],
    submitLabel: "Send reset link",
    successMessage:
      "If that address has an account, a password reset link is on its way.",
    links: [{ href: "/login", label: "Back to sign in" }],
    submit: ({ email }) => requestPasswordReset(email),
  },
  "confirm-reset": {
    title: "Choose a new password",
    description: "Enter the token from your link and a new password.",
    fields: ["token", "password"],
    submitLabel: "Update password",
    successMessage: "Your password has been updated. You can sign in now.",
    links: [{ href: "/login", label: "Sign in" }],
    submit: ({ token, password }) => confirmPasswordReset(token, password),
  },
};

const fieldLabels: Record<AuthFieldName, string> = {
  email: "Email address",
  password: "Password",
  token: "Verification or reset token",
};

const fieldAutoComplete: Record<AuthFieldName, string> = {
  email: "email",
  password: "new-password",
  token: "one-time-code",
};

function autoCompleteFor(field: AuthFieldName, variant: AuthFormVariant): string {
  if (field === "password" && variant === "login") {
    return "current-password";
  }
  return fieldAutoComplete[field];
}

function readString(value: FormDataEntryValue | null): string {
  return typeof value === "string" ? value : "";
}

function clearPasswordField(form: HTMLFormElement): void {
  const field = form.elements.namedItem("password");
  if (field instanceof HTMLInputElement) {
    field.value = "";
  }
}

export function AuthForm({
  variant,
  initialToken = "",
}: {
  variant: AuthFormVariant;
  initialToken?: string;
}) {
  const config = variants[variant];
  const router = useRouter();
  const linkedinOidcEnabled =
    process.env.NEXT_PUBLIC_LINKEDIN_OIDC_ENABLED === "true";
  const [fieldErrors, setFieldErrors] = useState<AuthFieldErrors>({});
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [successMessage, setSuccessMessage] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const formData = new FormData(form);
    const values: AuthValues = {
      email: readString(formData.get("email")),
      password: readString(formData.get("password")),
      token: readString(formData.get("token")),
    };
    clearPasswordField(form);

    const errors: AuthFieldErrors = {};
    if (config.fields.includes("email")) {
      const error = validateEmail(values.email);
      if (error) {
        errors.email = error;
      }
    }
    if (config.fields.includes("password")) {
      const error =
        variant === "login"
          ? values.password.length === 0
            ? PASSWORD_REQUIRED
            : undefined
          : validatePassword(values.password);
      if (error) {
        errors.password = error;
      }
    }
    if (config.fields.includes("token")) {
      const error = validateToken(values.token);
      if (error) {
        errors.token = error;
      }
    }

    setFieldErrors(errors);
    setErrorMessage(null);
    setSuccessMessage(null);

    if (Object.keys(errors).length > 0) {
      return;
    }

    setPending(true);
    try {
      await config.submit(values);
      setSuccessMessage(config.successMessage);
      if (config.redirectTo) {
        router.push(config.redirectTo);
        router.refresh();
      }
    } catch (error: unknown) {
      const mapped =
        error instanceof AuthApiError
          ? mapProblemToFormErrors({
              code: error.code,
              detail: error.detail,
              violations: error.violations,
            })
          : { fieldErrors: {}, message: NETWORK_ERROR };
      setFieldErrors(mapped.fieldErrors);
      setErrorMessage(mapped.message);
    } finally {
      clearPasswordField(form);
      setPending(false);
    }
  }

  return (
    <Card className="w-full max-w-md">
      <CardHeader>
        <CardTitle>{config.title}</CardTitle>
        <CardDescription>{config.description}</CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        {errorMessage ? (
          <Alert variant="destructive" aria-live="assertive">
            <AlertTitle>Unable to continue</AlertTitle>
            <AlertDescription>{errorMessage}</AlertDescription>
          </Alert>
        ) : null}

        {successMessage ? (
          <Alert aria-live="polite">
            <AlertTitle>Success</AlertTitle>
            <AlertDescription>{successMessage}</AlertDescription>
          </Alert>
        ) : null}

        <form onSubmit={handleSubmit} noValidate className="space-y-4">
          {config.fields.map((field) => {
            const error = fieldErrors[field];
            const inputId = `auth-${field}`;
            return (
              <div className="space-y-1.5" key={field}>
                <Label htmlFor={inputId}>{fieldLabels[field]}</Label>
                <Input
                  id={inputId}
                  name={field}
                  type={field === "password" ? "password" : field === "email" ? "email" : "text"}
                  autoComplete={autoCompleteFor(field, variant)}
                  autoCapitalize={field === "email" ? "none" : undefined}
                  defaultValue={field === "token" ? initialToken : undefined}
                  aria-invalid={Boolean(error)}
                  aria-describedby={error ? `${inputId}-error` : undefined}
                  disabled={pending}
                  required
                />
                {error ? (
                  <p id={`${inputId}-error`} className="text-xs text-destructive">
                    {error}
                  </p>
                ) : null}
              </div>
            );
          })}

          <Button type="submit" className="w-full" disabled={pending}>
            {pending ? "Working..." : config.submitLabel}
          </Button>
        </form>

        {variant === "login" ? (
          <div className="space-y-3">
            <div className="flex items-center gap-3">
              <span className="h-px flex-1 bg-border" aria-hidden="true" />
              <span className="text-xs text-muted-foreground">or</span>
              <span className="h-px flex-1 bg-border" aria-hidden="true" />
            </div>
            <a
              href={googleAuthorizationUrl()}
              className={buttonVariants({
                variant: "outline",
                className: "w-full",
              })}
            >
              Continue with Google
            </a>
            <p className="text-center text-xs text-muted-foreground">
              Opens Google in this browser to finish signing in.
            </p>
            <Button
              type="button"
              variant="outline"
              className="w-full"
              disabled
              aria-describedby="linkedin-oidc-status"
            >
              Continue with LinkedIn (unavailable)
            </Button>
            <p
              id="linkedin-oidc-status"
              className="text-center text-xs text-muted-foreground"
              role="status"
              aria-live="polite"
            >
              {linkedinOidcEnabled
                ? "LinkedIn sign-in is still disabled until app approval, credentials, and the server-side OIDC flow are configured."
                : "LinkedIn sign-in is not enabled for this app. Continue with email or Google."}
            </p>
          </div>
        ) : null}

        <div className="flex flex-wrap gap-x-4 gap-y-2 text-xs text-muted-foreground">
          {config.links.map((link) => (
            <Link
              key={link.href}
              href={link.href}
              className="transition-colors hover:text-foreground"
            >
              {link.label}
            </Link>
          ))}
        </div>
      </CardContent>
    </Card>
  );
}
