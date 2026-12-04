"use client";

import Link from "next/link";
import Image from "next/image";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { LockKeyhole } from "lucide-react";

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
    title: "Welcome Back",
    description: "Sign in to continue to your Lumio workspace.",
    fields: ["email", "password"],
    submitLabel: "Sign in",
    successMessage: "Signed in. Taking you to the workspace...",
    links: [{ href: "/forgot-password", label: "Forgot password?" }],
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
    description: "Enter the token from your link and the password you chose.",
    fields: ["token", "password"],
    submitLabel: "Verify email",
    successMessage: "Your email is verified. You can sign in now.",
    links: [
      { href: "/login", label: "Sign in or resend the link" },
      { href: "/forgot-password", label: "Didn't set this password?" },
    ],
    submit: ({ token, password }) => verifyEmail(token, password),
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
  if (field === "password" && (variant === "login" || variant === "verify-email")) {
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
  const [unverifiedEmail, setUnverifiedEmail] = useState<string | null>(null);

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
        variant === "login" || variant === "verify-email"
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
    setUnverifiedEmail(null);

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
      if (error instanceof AuthApiError && error.code === "EMAIL_NOT_VERIFIED") {
        setUnverifiedEmail(values.email);
      }
    } finally {
      clearPasswordField(form);
      setPending(false);
    }
  }

  async function resendVerification() {
    if (!unverifiedEmail) return;
    setPending(true);
    try {
      await requestVerification(unverifiedEmail);
      setErrorMessage(null);
      setUnverifiedEmail(null);
      setSuccessMessage(variants["request-verification"].successMessage);
    } catch {
      setErrorMessage(NETWORK_ERROR);
    } finally {
      setPending(false);
    }
  }

  const isAccountPage = variant === "login" || variant === "register";

  return (
    <div className={isAccountPage ? "auth-card-stage w-full max-w-md" : "w-full max-w-md"}>
    {isAccountPage ? <div className="auth-wordmark" aria-label="Lumio"><span className="auth-wordmark-mark" aria-hidden="true">L</span><span>Lumio</span></div> : null}
    <Card className={`w-full ${isAccountPage ? "auth-card shadow-2xl shadow-violet-950/10 backdrop-blur-xl" : "max-w-md"}`}>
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

        {unverifiedEmail ? (
          <Button type="button" variant="outline" className="w-full" disabled={pending} onClick={() => void resendVerification()}>
            Send a new verification link
          </Button>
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

        {isAccountPage ? (
          <div className="space-y-4 pt-1">
            <div className="flex items-center gap-3">
              <span className="h-px flex-1 bg-border" aria-hidden="true" />
              <span className="text-[11px] font-medium uppercase tracking-[0.18em] text-muted-foreground">or continue with</span>
              <span className="h-px flex-1 bg-border" aria-hidden="true" />
            </div>
            <div className="grid grid-cols-2 gap-3">
              <a href={googleAuthorizationUrl()} className="auth-provider-tile" aria-label="Continue with Google" title="Continue with Google">
                <Image src="https://developers.google.com/static/identity/images/g-logo.png" alt="" width={24} height={24} unoptimized />
                <span>Google</span>
              </a>
              <button type="button" className="auth-provider-tile cursor-not-allowed opacity-55" disabled aria-describedby="linkedin-oidc-status" title="LinkedIn sign-in is unavailable">
                <span className="auth-linkedin-unavailable" aria-hidden="true"><LockKeyhole size={16} /></span>
                <span>LinkedIn</span>
              </button>
            </div>
            <p id="linkedin-oidc-status" className="text-center text-xs text-muted-foreground" role="status" aria-live="polite">
              {linkedinOidcEnabled
                ? "LinkedIn sign-in is not configured for this app yet."
                : "LinkedIn sign-in is unavailable. Continue with email or Google."}
            </p>
          </div>
        ) : null}

        {variant === "login" ? (
          <div className="flex flex-wrap items-center justify-between gap-3 border-t border-border/70 pt-4 text-xs">
            <p className="text-muted-foreground">Don&apos;t have an account? <Link href="/register" className="font-semibold text-primary hover:underline">Sign up now</Link></p>
            {config.links.map((link) => <Link key={link.href} href={link.href} className="text-muted-foreground transition-colors hover:text-foreground">{link.label}</Link>)}
          </div>
        ) : variant === "register" ? (
          <p className="border-t border-border/70 pt-4 text-center text-xs text-muted-foreground">Already have an account? <Link href="/login" className="font-semibold text-primary hover:underline">Sign in</Link></p>
        ) : <div className="flex flex-wrap gap-x-4 gap-y-2 text-xs text-muted-foreground">
          {config.links.map((link) => (
            <Link
              key={link.href}
              href={link.href}
              className="transition-colors hover:text-foreground"
            >
              {link.label}
            </Link>
          ))}
        </div>}
      </CardContent>
    </Card>
    </div>
  );
}
