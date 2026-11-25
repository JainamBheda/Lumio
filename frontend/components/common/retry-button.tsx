"use client";

import { RefreshCwIcon } from "lucide-react";

import { Button } from "@/components/ui/button";

export function RetryButton({ onRetry }: { onRetry: () => void }) {
  return (
    <Button type="button" onClick={onRetry}>
      <RefreshCwIcon aria-hidden="true" />
      Try again
    </Button>
  );
}
