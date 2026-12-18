"use client";

import { ErrorState } from "@/components/common/error-state";
import { RetryButton } from "@/components/common/retry-button";

import "./globals.css";

export default function GlobalError({
  retry,
}: {
  error: unknown;
  retry: () => void;
}) {
  return (
    <html lang="en" suppressHydrationWarning>
      <body className="flex min-h-dvh flex-col bg-background text-foreground">
        <title>Something went wrong | Pentalamp</title>
        <main id="main-content" className="flex flex-1 items-center">
          <ErrorState retry={<RetryButton onRetry={retry} />} />
        </main>
      </body>
    </html>
  );
}
