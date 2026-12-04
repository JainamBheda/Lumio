export type AuthFieldName = "email" | "password" | "token";

export type AuthFieldErrors = Partial<Record<AuthFieldName, string>>;

export type ProblemViolation = {
  field?: string;
  path?: string;
  name?: string;
  code?: string;
  message?: string;
  detail?: string;
};

export type ProblemResponse = {
  code?: string;
  detail?: string;
  violations?: ProblemViolation[];
};

export type AuthProblemResult = {
  fieldErrors: AuthFieldErrors;
  message: string;
};

export const EMAIL_ERROR = "Enter a valid email address.";
export const PASSWORD_ERROR =
  "Use 12 to 128 characters with at least one letter and one digit.";
export const TOKEN_ERROR = "Enter the token from your email link.";
export const CURRENT_PASSWORD_ERROR = "Enter your current password.";
export const GENERIC_ERROR = "Something went wrong. Please try again.";

const MESSAGES_BY_CODE: Record<string, string> = {
  UNAUTHORIZED: "The email or password is incorrect.",
  INVALID_CREDENTIALS: "The email or password is incorrect.",
  VALIDATION_FAILED: "Please correct the highlighted fields.",
  VALIDATION_ERROR: "Please correct the highlighted fields.",
  INVALID_TOKEN: "That link is invalid or has expired. Request a new one.",
  EMAIL_NOT_VERIFIED:
    "Verify your email before signing in. Use the link we sent, or request a new one.",
  PASSWORD_MISMATCH:
    "That password doesn't match this account. If you didn't set it, use Forgot password.",
  TOKEN_INVALID: "That link is invalid or has expired. Request a new one.",
  TOKEN_EXPIRED: "That link is invalid or has expired. Request a new one.",
  EXPIRED_TOKEN: "That link is invalid or has expired. Request a new one.",
  EMAIL_ALREADY_EXISTS: "We couldn't complete that request. Please try again.",
  CONFLICT: "We couldn't complete that request. Please try again.",
  RATE_LIMITED: "Too many attempts. Please wait a moment and try again.",
  CSRF_MISMATCH: "Your session expired. Please refresh the page and try again.",
  INVALID_CSRF: "Your session expired. Please refresh the page and try again.",
};

const FIELD_MESSAGES: Record<AuthFieldName, string> = {
  email: EMAIL_ERROR,
  password: "Check your password and try again.",
  token: TOKEN_ERROR,
};

export function validateEmail(value: string): string | undefined {
  const email = value.trim();
  if (
    email.length === 0 ||
    email.length > 254 ||
    !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)
  ) {
    return EMAIL_ERROR;
  }
  return undefined;
}

export function validatePassword(value: string): string | undefined {
  if (
    value.length < 12 ||
    value.length > 128 ||
    !/[A-Za-z]/.test(value) ||
    !/[0-9]/.test(value)
  ) {
    return PASSWORD_ERROR;
  }
  return undefined;
}

export function validateToken(value: string): string | undefined {
  if (value.trim().length === 0) {
    return TOKEN_ERROR;
  }
  return undefined;
}

/**
 * Account linking re-verifies an existing password, which may predate the
 * registration policy, so only presence and the backend length cap apply.
 */
export function validateCurrentPassword(value: string): string | undefined {
  if (value.length === 0) {
    return CURRENT_PASSWORD_ERROR;
  }
  if (value.length > 128) {
    return "Enter a password of 128 characters or fewer.";
  }
  return undefined;
}

function normalizeField(value: unknown): AuthFieldName | undefined {
  if (typeof value !== "string") {
    return undefined;
  }
  const field = value.toLowerCase();
  if (field.includes("email")) {
    return "email";
  }
  if (field.includes("password")) {
    return "password";
  }
  if (field.includes("token")) {
    return "token";
  }
  return undefined;
}

function violationMessage(violation: ProblemViolation, field: AuthFieldName): string {
  if (typeof violation.code === "string") {
    const mapped = MESSAGES_BY_CODE[violation.code.toUpperCase()];
    if (mapped && mapped !== GENERIC_ERROR) {
      return mapped;
    }
  }
  return FIELD_MESSAGES[field];
}

/**
 * Converts an RFC 9457 problem response into fixed, client-safe copy. Server
 * `detail` and violation `message` values are deliberately not rendered so an
 * exception string (or a submitted password) can never be echoed back.
 */
export function mapProblemToFormErrors(
  problem: ProblemResponse | null | undefined,
): AuthProblemResult {
  const fieldErrors: AuthFieldErrors = {};

  if (Array.isArray(problem?.violations)) {
    for (const violation of problem.violations) {
      if (typeof violation !== "object" || violation === null) {
        continue;
      }
      const field = normalizeField(
        violation.field ?? violation.path ?? violation.name,
      );
      if (field && !fieldErrors[field]) {
        fieldErrors[field] = violationMessage(violation, field);
      }
    }
  }

  const code = typeof problem?.code === "string" ? problem.code.toUpperCase() : "";
  const hasFieldErrors = Object.keys(fieldErrors).length > 0;
  const message =
    MESSAGES_BY_CODE[code] ??
    (hasFieldErrors ? MESSAGES_BY_CODE.VALIDATION_FAILED : GENERIC_ERROR);

  return { fieldErrors, message };
}
