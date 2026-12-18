import type { Metadata } from "next";

import { AuthForm } from "@/components/auth/auth-form";
import { AuthShell } from "@/components/auth/auth-shell";

export const metadata: Metadata = {
  title: "Reset password",
  description: "Request a password reset link for your Pentalamp account.",
};

export default function ForgotPasswordPage() {
  return (
    <AuthShell heading="Reset your password">
      <AuthForm variant="request-reset" />
    </AuthShell>
  );
}
