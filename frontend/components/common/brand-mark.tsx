import Image from "next/image";

import { cn } from "@/lib/utils";

/** The Pentalamp logo. Decorative: the name is always written or announced next to it. */
export function BrandMark({ className, large = false }: { className?: string; large?: boolean }) {
  const size = large ? 560 : 128;
  return (
    <Image src={`/brand/mark-${size}.webp`} width={size} height={size} alt="" unoptimized loading="eager"
      className={cn("size-8 shrink-0", className)} />
  );
}
