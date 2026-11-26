import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { AuthForm } from "@/components/auth/auth-form";

export const metadata: Metadata = {
  title: "Verify email",
  description: "Verify the email address on your Lumio account.",
};

type TokenSearchParams = {
  searchParams: Promise<{ token?: string | string[] }>;
};

async function VerifyEmailForm({ searchParams }: TokenSearchParams) {
  const { token } = await searchParams;
  const initialToken = Array.isArray(token)
    ? (token[0] ?? "")
    : typeof token === "string"
      ? token
      : "";

  return <AuthForm variant="verify-email" initialToken={initialToken} />;
}

export default function VerifyEmailPage({ searchParams }: TokenSearchParams) {
  return (
    <main
      id="main-content"
      className="layout-container flex flex-1 flex-col items-center justify-center gap-6 py-12"
    >
      <h1 className="sr-only">Verify your email</h1>
      <Suspense
        fallback={
          <div
            aria-hidden="true"
            className="h-80 w-full max-w-md rounded-xl bg-muted/40"
          />
        }
      >
        <VerifyEmailForm searchParams={searchParams} />
      </Suspense>
      <Link
        href="/"
        className="text-xs text-muted-foreground transition-colors hover:text-foreground"
      >
        Back to site
      </Link>
    </main>
  );
}
