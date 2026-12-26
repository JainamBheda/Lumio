"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState, type FormEvent } from "react";
import { EyeIcon, EyeOffIcon } from "lucide-react";

import { BrandMark } from "@/components/common/brand-mark";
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
  getCsrfToken,
  login,
  oidcAuthorizationUrl,
  register,
  requestPasswordReset,
} from "@/lib/auth-api";
import { creditStore } from "@/lib/credits-api";
import { pageCache } from "@/lib/page-cache";
import { draftStore } from "@/lib/outreach-store";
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
  successMessage?: string;
  links: readonly SuccessLink[];
  redirectTo?: string;
  submit: (values: AuthValues) => Promise<unknown>;
};

const NETWORK_ERROR = "We couldn't reach the service. Please try again.";
const PASSWORD_REQUIRED = "Enter your password.";

const variants: Record<AuthFormVariant, VariantConfig> = {
  register: {
    title: "Create your account",
    description: "Free for students and fresh graduates.",
    fields: ["email", "password"],
    submitLabel: "Create account",
    links: [],
    // A new account has no profile yet, and the workspace would send it to onboarding anyway.
    redirectTo: "/onboarding",
    submit: ({ email, password }) => register(email, password),
  },
  login: {
    title: "Welcome back",
    description: "Sign in to your Pentalamp workspace.",
    fields: ["email", "password"],
    submitLabel: "Sign in",
    links: [],
    // Apply Jobs is the home of the workspace: matches and the getting-started steps.
    redirectTo: "/jobs",
    submit: ({ email, password }) => login(email, password),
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
  token: "Reset token",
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
  const [fieldErrors, setFieldErrors] = useState<AuthFieldErrors>({});
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [successMessage, setSuccessMessage] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  const [showPassword, setShowPassword] = useState(false);

  // While the form is being filled in, fetch the token the submit needs and the page it leads to, so
  // submitting waits for the sign-in alone.
  useEffect(() => {
    if (!config.redirectTo) return;
    void getCsrfToken().catch(() => undefined);
    router.prefetch(config.redirectTo);
  }, [config.redirectTo, router]);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const formData = new FormData(form);
    const values: AuthValues = {
      email: readString(formData.get("email")),
      password: readString(formData.get("password")),
      token: readString(formData.get("token")),
    };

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
    let leaving = false;
    try {
      await config.submit(values);
      clearPasswordField(form);
      setSuccessMessage(config.successMessage ?? null);
      if (config.redirectTo) {
        // Another account may have used this tab before; its balance and emails must not show.
        creditStore.reset();
        draftStore.reset();
        const used = pageCache.used();
        pageCache.clear();
        leaving = true;
        // Next.js keeps visited pages alive, so after someone else's session only a full load clears them.
        if (used) window.location.assign(config.redirectTo);
        else router.push(config.redirectTo);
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
      clearPasswordField(form);
    } finally {
      // The button stays busy until the next page replaces this one.
      if (!leaving) setPending(false);
    }
  }

  const isAccountPage = variant === "login" || variant === "register";

  return (
    <div className="auth-card-stage w-full max-w-sm 2xl:max-w-md">
      <Link href="/" className="mb-5 flex items-center justify-center gap-2.5 text-2xl font-semibold tracking-tight md:hidden" aria-label="Pentalamp home">
        <BrandMark className="size-10" />
        <span>Pentalamp</span>
      </Link>
      <Card className="w-full md:overflow-visible md:bg-transparent md:py-0 md:ring-0 md:*:px-0">
        <CardHeader className="text-center">
          <CardTitle className="text-xl md:text-3xl md:font-semibold md:tracking-tight">{config.title}</CardTitle>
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

          {isAccountPage ? (
            <>
              <div className="space-y-2">
                <Button asChild variant="outline" size="lg" className="h-11 w-full">
                  <a href={oidcAuthorizationUrl("google")}>
                    <GoogleMark />
                    Continue with Google
                  </a>
                </Button>
                <Button asChild variant="outline" size="lg" className="h-11 w-full">
                  <a href={oidcAuthorizationUrl("linkedin")}>
                    <LinkedInMark />
                    Continue with LinkedIn
                  </a>
                </Button>
              </div>
              <div className="flex items-center gap-3 text-xs text-muted-foreground">
                <span className="h-px flex-1 bg-border" aria-hidden="true" />
                or
                <span className="h-px flex-1 bg-border" aria-hidden="true" />
              </div>
            </>
          ) : null}

          <form onSubmit={handleSubmit} noValidate className="space-y-4">
            {config.fields.map((field) => {
              const error = fieldErrors[field];
              const inputId = `auth-${field}`;
              const isPassword = field === "password";
              const hint = isPassword && variant !== "login" && !error;
              return (
                <div className="space-y-1.5" key={field}>
                  <div className="flex items-center justify-between gap-3">
                    <Label htmlFor={inputId}>{fieldLabels[field]}</Label>
                    {isPassword && variant === "login" ? (
                      <Link href="/forgot-password" className="text-xs text-muted-foreground hover:text-foreground">
                        Forgot password?
                      </Link>
                    ) : null}
                  </div>
                  <div className="relative">
                    <Input
                      id={inputId}
                      name={field}
                      type={isPassword ? (showPassword ? "text" : "password") : field === "email" ? "email" : "text"}
                      autoComplete={autoCompleteFor(field, variant)}
                      autoCapitalize={field === "token" ? undefined : "none"}
                      spellCheck={false}
                      defaultValue={field === "token" ? initialToken : undefined}
                      aria-invalid={Boolean(error)}
                      aria-describedby={error ? `${inputId}-error` : hint ? `${inputId}-hint` : undefined}
                      className={isPassword ? "h-11 pr-11" : "h-11"}
                      disabled={pending}
                      required
                    />
                    {isPassword ? (
                      <button
                        type="button"
                        className="absolute inset-y-0 right-0 flex w-11 items-center justify-center rounded-md text-muted-foreground hover:text-foreground"
                        aria-label={showPassword ? "Hide password" : "Show password"}
                        aria-pressed={showPassword}
                        onClick={() => setShowPassword((shown) => !shown)}
                      >
                        {showPassword ? <EyeOffIcon className="size-4" aria-hidden="true" /> : <EyeIcon className="size-4" aria-hidden="true" />}
                      </button>
                    ) : null}
                  </div>
                  {error ? (
                    <p id={`${inputId}-error`} className="text-xs text-destructive">
                      {error}
                    </p>
                  ) : null}
                  {hint ? (
                    <p id={`${inputId}-hint`} className="text-xs text-muted-foreground">
                      At least 12 characters, with a letter and a number.
                    </p>
                  ) : null}
                </div>
              );
            })}

            <Button type="submit" size="lg" className="h-11 w-full" disabled={pending}>
              {pending ? "Working..." : config.submitLabel}
            </Button>
          </form>

          {variant === "login" ? (
            <p className="text-center text-sm text-muted-foreground">
              New to Pentalamp? <Link href="/register" className="font-semibold link-brand">Create an account</Link>
            </p>
          ) : variant === "register" ? (
            <p className="text-center text-sm text-muted-foreground">
              Already have an account? <Link href="/login" className="font-semibold link-brand">Sign in</Link>
            </p>
          ) : (
            <div className="flex flex-wrap justify-center gap-x-4 gap-y-2 text-sm text-muted-foreground">
              {config.links.map((link) => (
                <Link key={link.href} href={link.href} className="transition-colors hover:text-foreground">
                  {link.label}
                </Link>
              ))}
            </div>
          )}

          {isAccountPage ? (
            <p className="text-center text-xs leading-5 text-muted-foreground">
              By continuing, you agree to the <Link href="/terms" className="link-brand">Terms of Service</Link> and confirm
              you have read the <Link href="/privacy" className="link-brand">Privacy Policy</Link>.
            </p>
          ) : null}
        </CardContent>
      </Card>
    </div>
  );
}

/** Google's four-colour mark, inlined so the page makes no third-party request. */
function GoogleMark() {
  return (
    <svg viewBox="0 0 48 48" className="size-5" aria-hidden="true">
      <path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z" />
      <path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z" />
      <path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z" />
      <path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z" />
    </svg>
  );
}

/** LinkedIn's "in" mark in its brand blue, inlined for the same reason. */
function LinkedInMark() {
  return (
    <svg viewBox="0 0 24 24" className="size-5" aria-hidden="true">
      {/* The letters are cut out of the blue; this keeps them white on a dark page. */}
      <path fill="#fff" d="M2 2h20v20H2z" />
      <path
        fill="#0A66C2"
        d="M20.447 20.452h-3.554v-5.569c0-1.328-.027-3.037-1.852-3.037-1.853 0-2.136 1.445-2.136 2.939v5.667H9.351V9h3.414v1.561h.046c.477-.9 1.637-1.85 3.37-1.85 3.601 0 4.267 2.37 4.267 5.455v6.286zM5.337 7.433a2.062 2.062 0 0 1-2.063-2.065 2.064 2.064 0 1 1 2.063 2.065zm1.782 13.019H3.555V9h3.564v11.452zM22.225 0H1.771C.792 0 0 .774 0 1.729v20.542C0 23.227.792 24 1.771 24h20.451C23.2 24 24 23.227 24 22.271V1.729C24 .774 23.2 0 22.222 0h.003z"
      />
    </svg>
  );
}
