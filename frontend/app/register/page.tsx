import type { Metadata } from "next";

import { AuthForm } from "@/components/auth/auth-form";
import { AuthShell } from "@/components/auth/auth-shell";

export const metadata: Metadata = {
  title: "Create account",
  description: "Create a Pentalamp account with your email address and a password.",
};

export default function RegisterPage() {
  return (
    <AuthShell heading="Create an account">
      <AuthForm variant="register" />
    </AuthShell>
  );
}
