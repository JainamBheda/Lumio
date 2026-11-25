import type { ReactNode } from "react";

import { DevelopmentBanner } from "@/components/common/development-banner";
import { EmptyTable } from "@/components/common/empty-table";
import { PageHeader } from "@/components/common/page-header";
import {
  Card,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";

type PlannedCard = {
  title: string;
  description: string;
};

type PlaceholderTable = {
  title: string;
  description: string;
  columns: readonly string[];
};

type SectionPlaceholderProps = {
  title: string;
  description: string;
  planned: readonly PlannedCard[];
  table?: PlaceholderTable;
  actions?: ReactNode;
};

export function SectionPlaceholder({
  title,
  description,
  planned,
  table,
  actions,
}: SectionPlaceholderProps) {
  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Development preview"
        title={title}
        description={description}
        actions={actions}
      />

      <DevelopmentBanner />

      <section aria-labelledby="planned-work-heading" className="space-y-3">
        <h2
          id="planned-work-heading"
          className="text-sm font-semibold tracking-tight"
        >
          Planned module boundaries
        </h2>
        <div className="grid gap-4 md:grid-cols-2">
          {planned.map((item) => (
            <Card key={item.title} size="sm">
              <CardHeader>
                <p className="text-[0.65rem] font-semibold tracking-[0.16em] text-brand uppercase">
                  Planned
                </p>
                <CardTitle>{item.title}</CardTitle>
                <CardDescription>{item.description}</CardDescription>
              </CardHeader>
            </Card>
          ))}
        </div>
      </section>

      {table ? (
        <EmptyTable
          title={table.title}
          description={table.description}
          columns={table.columns}
        />
      ) : null}
    </div>
  );
}
