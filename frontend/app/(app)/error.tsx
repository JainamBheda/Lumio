"use client";

import { ErrorState } from "@/components/common/error-state";
import { RetryButton } from "@/components/common/retry-button";

export default function Error({
  retry,
}: {
  error: unknown;
  retry: () => void;
}) {
  return <ErrorState retry={<RetryButton onRetry={retry} />} />;
}
