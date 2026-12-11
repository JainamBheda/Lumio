import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { gmailNotice } from "@/lib/gmail-api";

type GmailNoticeFromSearchParamsProps = {
  searchParams: Promise<{ gmail?: string | string[] }>;
};

/**
 * What happened on Google's consent page, from `?gmail=` on the way back. Only known results are shown, with Lumio's
 * own fixed text. Reads the request-time `searchParams` inside a Suspense boundary so the rest of the page stays static.
 */
export async function GmailNoticeFromSearchParams({ searchParams }: GmailNoticeFromSearchParamsProps) {
  const { gmail } = await searchParams;
  const notice = gmailNotice(gmail);
  if (!notice) return null;
  const error = notice.tone === "error";
  return (
    <Alert variant={error ? "destructive" : "default"} role={error ? "alert" : "status"} aria-live={error ? "assertive" : "polite"}>
      <AlertTitle>{notice.title}</AlertTitle>
      <AlertDescription>{notice.text}</AlertDescription>
    </Alert>
  );
}
