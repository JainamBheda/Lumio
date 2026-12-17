"use client";

import { createContext, useContext, useEffect, useState, type ReactNode } from "react";
import { usePathname, useRouter } from "next/navigation";
import { onboardingRedirect } from "@/lib/profile-onboarding";

import { LoadingPanel } from "@/components/common/loading-panel";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { getCandidateProfile, ProfileApiError } from "@/lib/profile-api";

const ProfileChecked = createContext(true);

/**
 * Whether the profile check let the page through. Pages mount before the check finishes, so one that writes
 * on mount waits for this; reads need not.
 */
export function useProfileChecked(): boolean {
  return useContext(ProfileChecked);
}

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
  return (
    <>
      {allowed ? null : status === "error" ? (
        <Card className="mx-auto mt-10 w-full max-w-xl">
          <CardHeader><CardTitle>Profile unavailable</CardTitle><CardDescription>{message}</CardDescription></CardHeader>
          <CardContent><Button onClick={() => { setStatus("loading"); setAttempt((value) => value + 1); }}>Try again</Button></CardContent>
        </Card>
      ) : (
        <LoadingPanel />
      )}
      {/* The page mounts at once, hidden, so its own requests run while the profile is checked. */}
      <div hidden={!allowed} className="contents">
        <ProfileChecked.Provider value={allowed}>{children}</ProfileChecked.Provider>
      </div>
    </>
  );
}
