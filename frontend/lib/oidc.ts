import { AuthApiError, type OidcProvider } from "./auth-api.ts";
import { mapProblemToFormErrors } from "./auth-validation.ts";

export const OIDC_STATUSES = [
  "success",
  "failed",
  "link-required",
  "linked",
  "unavailable",
] as const;

export type OidcStatus = (typeof OIDC_STATUSES)[number];
export type OidcPage = "login" | "settings";

export const OIDC_PROVIDER_NAMES: Readonly<Record<OidcProvider, string>> = {
  google: "Google",
  linkedin: "LinkedIn",
};

export const LINK_PASSWORD_ERROR = "That password isn't correct. Please try again.";

type Messages = Readonly<Record<OidcStatus, string>>;

const LOGIN_MESSAGES: Readonly<Record<OidcProvider, Messages>> = {
  google: {
    success: "Google sign-in complete. You're signed in.",
    failed:
      "Google sign-in couldn't be completed. Please try again or use your password.",
    "link-required":
      "That Google address already has a Pentalamp account. Sign in with your password (use Forgot password if you need to), then link Google from Settings.",
    linked: "Google account linked. You can continue to your workspace.",
    unavailable: "Google sign-in isn't set up yet. Use your email and password.",
  },
  linkedin: {
    success: "LinkedIn sign-in complete. You're signed in.",
    failed:
      "LinkedIn sign-in couldn't be completed. Please try again or use your password. Your LinkedIn account needs a verified email address.",
    "link-required":
      "The email on that LinkedIn account already has a Pentalamp account. Sign in the way you usually do, then link LinkedIn from Settings. Linking needs a password: use Forgot password to set one.",
    linked: "LinkedIn account linked. You can continue to your workspace.",
    unavailable: "LinkedIn sign-in isn't set up yet. Use your email and password.",
  },
};

const SETTINGS_MESSAGES: Readonly<Record<OidcProvider, Messages>> = {
  google: {
    success: "Google sign-in complete.",
    failed: "Google couldn't be linked. Please try again.",
    "link-required":
      "That Google account belongs to another account. Sign in with the matching account, or try another Google account.",
    linked: "Google is now linked to your account.",
    unavailable: "Google sign-in isn't set up yet, so linking isn't available.",
  },
  linkedin: {
    success: "LinkedIn sign-in complete.",
    failed:
      "LinkedIn couldn't be linked. Check that your primary email on LinkedIn is the one you use here, then try again.",
    "link-required":
      "That LinkedIn account belongs to another account. Sign in with the matching account, or try another LinkedIn account.",
    linked: "LinkedIn is now linked to your account.",
    unavailable: "LinkedIn sign-in isn't set up yet, so linking isn't available.",
  },
};

/** Only exact, allowlisted single values become a status; all others are ignored. */
export function parseOidcStatus(value: unknown): OidcStatus | undefined {
  if (typeof value !== "string") {
    return undefined;
  }
  return OIDC_STATUSES.find((status) => status === value);
}

/** The provider a status is about. The backend names every provider except Google. */
export function parseOidcProvider(value: unknown): OidcProvider {
  return value === "linkedin" ? "linkedin" : "google";
}

/** Renders fixed copy only. Query values are never interpolated into messages. */
export function oidcStatusMessage(
  page: OidcPage,
  status: OidcStatus | undefined,
  provider: OidcProvider = "google",
): string | undefined {
  if (!status) {
    return undefined;
  }
  return (page === "login" ? LOGIN_MESSAGES : SETTINGS_MESSAGES)[provider][status];
}

export type OidcNoticeCopy = {
  role: "alert" | "status";
  ariaLive: "assertive" | "polite";
  title: string;
  message: string;
};

/** Accessible announcement contract used by the status notice UI. */
export function oidcStatusNoticeCopy(
  page: OidcPage,
  status: OidcStatus | undefined,
  provider: OidcProvider = "google",
): OidcNoticeCopy | undefined {
  const message = oidcStatusMessage(page, status, provider);
  if (!message) {
    return undefined;
  }

  const name = OIDC_PROVIDER_NAMES[provider];
  const isFailure =
    status === "failed" || status === "link-required" || status === "unavailable";
  return {
    role: isFailure ? "alert" : "status",
    ariaLive: isFailure ? "assertive" : "polite",
    title: isFailure ? `${name} sign-in needs attention` : `${name} account`,
    message,
  };
}

/**
 * Converts a link-start failure into fixed client-safe copy. Problem `detail`
 * and violation messages are discarded by `mapProblemToFormErrors`, so a
 * submitted password can never be echoed back to the page.
 */
export function oidcLinkErrorMessage(provider: OidcProvider, error: unknown): string {
  if (error instanceof AuthApiError) {
    if (error.code === "UNAUTHORIZED") {
      return LINK_PASSWORD_ERROR;
    }
    return mapProblemToFormErrors({
      code: error.code,
      detail: error.detail,
      violations: error.violations,
    }).message;
  }
  return `We couldn't start ${OIDC_PROVIDER_NAMES[provider]} linking. Please try again.`;
}
