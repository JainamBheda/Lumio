"use client";

import { useState, type ComponentProps } from "react";

import { Button } from "@/components/ui/button";
import { logout } from "@/lib/auth-api";
import { cn } from "@/lib/utils";

const LOGOUT_ERROR = "We couldn't sign you out. Please try again.";

type SessionActionsProps = {
  email?: string;
  className?: string;
  variant?: ComponentProps<typeof Button>["variant"];
  size?: ComponentProps<typeof Button>["size"];
};

export function SessionActions({
  email,
  className,
  variant = "ghost",
  size = "sm",
}: SessionActionsProps) {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleLogout() {
    setError(null);
    setPending(true);
    try {
      await logout();
      // A full page load, not router.push: Next.js keeps visited pages alive, which
      // would leave this button on "Working..." and the old account's data in memory.
      // eslint-disable-next-line @next/next/no-location-assign-relative-destination
      window.location.assign("/login");
    } catch {
      setError(LOGOUT_ERROR);
      setPending(false);
    }
  }

  return (
    <div className={cn("flex min-w-0 items-center gap-2", className)}>
      {email ? (
        <span className="hidden max-w-40 truncate text-xs text-muted-foreground lg:inline">
          {email}
        </span>
      ) : null}
      {error ? (
        <span role="alert" aria-live="assertive" className="text-xs text-destructive">
          {error}
        </span>
      ) : null}
      <Button
        type="button"
        variant={variant}
        size={size}
        onClick={handleLogout}
        disabled={pending}
      >
        {pending ? "Working..." : "Log out"}
      </Button>
    </div>
  );
}
