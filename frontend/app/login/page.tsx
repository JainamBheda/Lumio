import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { AuthForm } from "@/components/auth/auth-form";
import { OidcStatusFromSearchParams } from "@/components/auth/oidc-status-from-search-params";

export const metadata: Metadata = {
  title: "Sign in",
  description: "Sign in to your Lumio account.",
};

type LoginPageProps = {
  searchParams: Promise<{ oidc?: string | string[] }>;
};

export default function LoginPage({ searchParams }: LoginPageProps) {
  return (
    <main
      id="main-content"
      className="layout-container flex flex-1 flex-col items-center justify-center gap-6 py-12"
    >
      <h1 className="sr-only">Sign in</h1>
      <Suspense fallback={null}>
        <OidcStatusFromSearchParams
          page="login"
          searchParams={searchParams}
          className="w-full max-w-md"
        />
      </Suspense>
      <AuthForm variant="login" />
      <Link
        href="/"
        className="text-xs text-muted-foreground transition-colors hover:text-foreground"
      >
        Back to site
      </Link>
    </main>
  );
}
