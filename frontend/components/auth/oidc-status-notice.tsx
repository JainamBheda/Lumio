import {
  Alert,
  AlertDescription,
  AlertTitle,
} from "@/components/ui/alert";
import {
  oidcStatusNoticeCopy,
  type OidcPage,
  type OidcStatus,
} from "@/lib/google-oidc";

type OidcStatusNoticeProps = {
  page: OidcPage;
  status?: OidcStatus;
  className?: string;
};

/** Announces only allowlisted OIDC statuses using fixed, client-safe copy. */
export function OidcStatusNotice({
  page,
  status,
  className,
}: OidcStatusNoticeProps) {
  const copy = oidcStatusNoticeCopy(page, status);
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
