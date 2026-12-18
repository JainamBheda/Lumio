import type { Metadata } from "next";
import { Suspense } from "react";

import { AuthForm } from "@/components/auth/auth-form";
import { AuthShell } from "@/components/auth/auth-shell";

export const metadata: Metadata = {
  title: "Choose a new password",
  description: "Set a new password for your Pentalamp account.",
};

type TokenSearchParams = {
  searchParams: Promise<{ token?: string | string[] }>;
};

async function ResetPasswordForm({ searchParams }: TokenSearchParams) {
  const { token } = await searchParams;
  const initialToken = Array.isArray(token)
    ? (token[0] ?? "")
    : typeof token === "string"
      ? token
      : "";

  return <AuthForm variant="confirm-reset" initialToken={initialToken} />;
}

export default function ResetPasswordPage({ searchParams }: TokenSearchParams) {
  return (
    <AuthShell heading="Choose a new password">
      <Suspense
        fallback={
          <div
            aria-hidden="true"
            className="h-80 w-full max-w-sm 2xl:max-w-md rounded-xl bg-muted/40"
          />
        }
      >
        <ResetPasswordForm searchParams={searchParams} />
      </Suspense>
    </AuthShell>
  );
}
