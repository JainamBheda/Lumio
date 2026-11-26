import type { Metadata } from "next";
import Link from "next/link";

import { AuthForm } from "@/components/auth/auth-form";

export const metadata: Metadata = {
  title: "Sign in",
  description: "Sign in to your Lumio account.",
};

export default function LoginPage() {
  return (
    <main
      id="main-content"
      className="layout-container flex flex-1 flex-col items-center justify-center gap-6 py-12"
    >
      <h1 className="sr-only">Sign in</h1>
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
