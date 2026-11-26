import {
  parseOidcStatus,
  type OidcPage,
} from "@/lib/google-oidc";

import { OidcStatusNotice } from "./oidc-status-notice";

type OidcStatusFromSearchParamsProps = {
  page: OidcPage;
  searchParams: Promise<{ oidc?: string | string[] }>;
  className?: string;
};

/**
 * Reads the request-time `searchParams` promise inside a Suspense boundary so
 * the rest of the page can stay in the static shell.
 */
export async function OidcStatusFromSearchParams({
  page,
  searchParams,
  className,
}: OidcStatusFromSearchParamsProps) {
  const { oidc } = await searchParams;
  return (
    <OidcStatusNotice
      page={page}
      status={parseOidcStatus(oidc)}
      className={className}
    />
  );
}
