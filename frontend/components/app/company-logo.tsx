"use client";

import { useEffect, useState } from "react";

import { loadCompanyLogo } from "@/lib/career-api";
import { monogram } from "@/lib/matches-api";
import { cn } from "@/lib/utils";

/** The same employer always gets the same tint, so its cards are easy to spot in a list. */
const TINTS = ["bg-amber/30", "bg-pumpkin/25", "bg-salmon/30"];

/** Object URLs of logos already loaded on this page, shared by every card of the same employer. */
const loaded = new Map<string, Promise<string | null>>();

function logoUrl(companyId: string): Promise<string | null> {
  let url = loaded.get(companyId);
  if (!url) {
    url = loadCompanyLogo(companyId).then((blob) => (blob ? URL.createObjectURL(blob) : null));
    loaded.set(companyId, url);
  }
  return url;
}

/**
 * The employer's icon from its own site when Lumio has one, otherwise its initials. Decorative: the employer's name is
 * always written next to it.
 */
export function CompanyLogo({ company, companyId, hasLogo, className }: {
  company: string; companyId?: string; hasLogo?: boolean; className?: string;
}) {
  const [src, setSrc] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (!companyId || !hasLogo) return;
    let current = true;
    void logoUrl(companyId).then((url) => {
      if (current) setSrc(url);
    });
    return () => {
      current = false;
    };
  }, [companyId, hasLogo]);

  const box = cn("flex size-11 shrink-0 items-center justify-center overflow-hidden rounded-lg", className);
  if (src && !failed) {
    return (
      <div className={cn(box, "border bg-white p-1.5")} aria-hidden="true">
        {/* A same-session blob URL, so next/image's optimiser can't fetch it. */}
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src={src} alt="" className="size-full object-contain" onError={() => setFailed(true)} />
      </div>
    );
  }
  return (
    <div className={cn(box, "text-sm font-semibold", TINTS[[...company].reduce((sum, letter) => sum + letter.charCodeAt(0), 0) % TINTS.length])} aria-hidden="true">
      {monogram(company)}
    </div>
  );
}
