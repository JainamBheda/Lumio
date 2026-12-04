"use client";

import { useEffect, useState, type ReactNode } from "react";
import { usePathname, useRouter } from "next/navigation";
import { onboardingRedirect } from "@/lib/profile-onboarding";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { getCandidateProfile, ProfileApiError } from "@/lib/profile-api";

export function ProfileOnboardingGate({ children }: { children: ReactNode }) {
  const pathname = usePathname();
  const router = useRouter();
  const [status, setStatus] = useState<"loading" | "ready" | "error">("loading");
  const [complete, setComplete] = useState(false);
  const [message, setMessage] = useState("We couldn't load your profile.");
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let active = true;
    getCandidateProfile()
      .then((profile) => {
        if (!active) return;
        setComplete(profile.complete);
        setStatus("ready");
      })
      .catch((error: unknown) => {
        if (!active) return;
        if (error instanceof ProfileApiError && error.status === 401) {
          router.replace("/login");
          return;
        }
        setMessage(error instanceof Error ? error.message : "We couldn't load your profile.");
        setStatus("error");
      });
    return () => { active = false; };
  }, [attempt, router]);
  useEffect(() => {
    const refresh = (event: Event) => {
      // Apply completion immediately so navigation after saving is not bounced back.
      const saved = (event as CustomEvent<{ complete?: boolean } | null>).detail?.complete;
      if (typeof saved === "boolean") setComplete(saved);
      setAttempt((value) => value + 1);
    };
    window.addEventListener("lumio:profile-updated", refresh);
    return () => window.removeEventListener("lumio:profile-updated", refresh);
  }, []);
  useEffect(() => {
    if (status !== "ready") return;
    const target = onboardingRedirect(complete, pathname);
    if (target) router.replace(target);
  }, [complete, pathname, router, status]);

  const allowed = status === "ready" && onboardingRedirect(complete, pathname) === null;
  if (allowed) return children;
  if (status === "error") {
    return (
      <main className="mx-auto flex min-h-dvh max-w-xl items-center px-4">
        <Card className="w-full">
          <CardHeader><CardTitle>Profile unavailable</CardTitle><CardDescription>{message}</CardDescription></CardHeader>
          <CardContent><Button onClick={() => { setStatus("loading"); setAttempt((value) => value + 1); }}>Try again</Button></CardContent>
        </Card>
      </main>
    );
  }
  return <div className="flex min-h-dvh items-center justify-center text-sm text-muted-foreground" role="status">Loading your profile…</div>;
}
