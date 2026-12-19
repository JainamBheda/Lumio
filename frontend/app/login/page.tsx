import type { Metadata } from "next";
import { Suspense } from "react";

import { AuthForm } from "@/components/auth/auth-form";
import { AuthShell } from "@/components/auth/auth-shell";
import { OidcStatusFromSearchParams } from "@/components/auth/oidc-status-from-search-params";

export const metadata: Metadata = {
  title: "Sign in",
  description: "Sign in to your Pentalamp account.",
};

type LoginPageProps = {
  searchParams: Promise<{ oidc?: string | string[]; provider?: string | string[] }>;
};

export default function LoginPage({ searchParams }: LoginPageProps) {
  return (
    <AuthShell heading="Sign in">
      <Suspense fallback={null}>
        <OidcStatusFromSearchParams
          page="login"
          searchParams={searchParams}
          className="w-full max-w-sm 2xl:max-w-md"
        />
      </Suspense>
      <AuthForm variant="login" />
    </AuthShell>
  );
}
