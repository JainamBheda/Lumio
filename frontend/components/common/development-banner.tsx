import { InfoIcon } from "lucide-react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { site } from "@/lib/site";
import { cn } from "@/lib/utils";

export function DevelopmentBanner({ className }: { className?: string }) {
  return (
    <Alert className={cn("border-brand/25 bg-brand/5 text-brand", className)}>
      <InfoIcon aria-hidden="true" />
      <AlertTitle>Development preview</AlertTitle>
      <AlertDescription className="text-foreground/75">
        {site.developmentNotice}
      </AlertDescription>
    </Alert>
  );
}
