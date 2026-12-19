import {
  parseOidcProvider,
  parseOidcStatus,
  type OidcPage,
} from "@/lib/oidc";

import { OidcStatusNotice } from "./oidc-status-notice";

type OidcStatusFromSearchParamsProps = {
  page: OidcPage;
  searchParams: Promise<{ oidc?: string | string[]; provider?: string | string[] }>;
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
  const { oidc, provider } = await searchParams;
  return (
    <OidcStatusNotice
      page={page}
      status={parseOidcStatus(oidc)}
      provider={parseOidcProvider(provider)}
      className={className}
    />
  );
}
