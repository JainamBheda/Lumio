import {
  Alert,
  AlertDescription,
  AlertTitle,
} from "@/components/ui/alert";
import type { OidcProvider } from "@/lib/auth-api";
import {
  oidcStatusNoticeCopy,
  type OidcPage,
  type OidcStatus,
} from "@/lib/oidc";

type OidcStatusNoticeProps = {
  page: OidcPage;
  status?: OidcStatus;
  provider: OidcProvider;
  className?: string;
};

/** Announces only allowlisted OIDC statuses using fixed, client-safe copy. */
export function OidcStatusNotice({
  page,
  status,
  provider,
  className,
}: OidcStatusNoticeProps) {
  const copy = oidcStatusNoticeCopy(page, status, provider);
  if (!copy) {
    return null;
  }

  return (
    <Alert
      variant={copy.role === "alert" ? "destructive" : "default"}
      role={copy.role}
      aria-live={copy.ariaLive}
      className={className}
    >
      <AlertTitle>{copy.title}</AlertTitle>
      <AlertDescription>{copy.message}</AlertDescription>
    </Alert>
  );
}
