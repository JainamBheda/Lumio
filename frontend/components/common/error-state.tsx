import type { ReactNode } from "react";
import { TriangleAlertIcon } from "lucide-react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";

type ErrorStateProps = {
  title?: string;
  description?: string;
  retry?: ReactNode;
};

export function ErrorState({
  title = "Something went wrong",
  description = "This section could not be displayed. No product data was changed.",
  retry,
}: ErrorStateProps) {
  return (
    <div className="mx-auto flex w-full max-w-2xl flex-col items-start gap-6 px-[var(--page-gutter)] py-12">
      <Alert variant="destructive">
        <TriangleAlertIcon aria-hidden="true" />
        <AlertTitle>{title}</AlertTitle>
        <AlertDescription>{description}</AlertDescription>
      </Alert>
      {retry ? <div className="flex flex-wrap gap-2">{retry}</div> : null}
    </div>
  );
}
