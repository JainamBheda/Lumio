import type { Metadata } from "next";
import Link from "next/link";

import { AuthForm } from "@/components/auth/auth-form";

export const metadata: Metadata = {
  title: "Create account",
  description: "Create a Lumio account with your email address and a password.",
};

export default function RegisterPage() {
  return (
    <main
      id="main-content"
      className="layout-container flex flex-1 flex-col items-center justify-center gap-6 py-12"
    >
      <h1 className="sr-only">Create an account</h1>
      <AuthForm variant="register" />
      <Link
        href="/"
        className="text-xs text-muted-foreground transition-colors hover:text-foreground"
      >
        Back to site
      </Link>
    </main>
  );
}
