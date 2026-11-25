import Link from "next/link";
import { CompassIcon } from "lucide-react";

import { Button } from "@/components/ui/button";
import {
  Empty,
  EmptyContent,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from "@/components/ui/empty";

type NotFoundStateProps = {
  href?: "/" | "/dashboard";
  label?: string;
};

export function NotFoundState({
  href = "/",
  label = "Back to home",
}: NotFoundStateProps) {
  return (
    <div className="mx-auto flex w-full max-w-2xl px-[var(--page-gutter)] py-12">
      <Empty className="border">
        <EmptyHeader>
          <EmptyMedia variant="icon">
            <CompassIcon aria-hidden="true" />
          </EmptyMedia>
          <EmptyTitle>Page not found</EmptyTitle>
          <EmptyDescription>
            This route is not part of the foundation preview. No product data
            was loaded.
          </EmptyDescription>
        </EmptyHeader>
        <EmptyContent>
          <Button asChild>
            <Link href={href}>{label}</Link>
          </Button>
        </EmptyContent>
      </Empty>
    </div>
  );
}
