import Link from "next/link";

import { BrandMark } from "@/components/common/brand-mark";
import { legal } from "@/lib/legal";
import { site } from "@/lib/site";

export type LegalSection = { id: string; title: string; body: React.ReactNode };

/** A long public document: who it is from, a list of its sections, then the sections. */
export function LegalPage({ title, intro, sections }: { title: string; intro: React.ReactNode; sections: LegalSection[] }) {
  return (
    <div className="flex flex-1 flex-col">
      <header className="layout-container flex h-16 items-center">
        <Link href="/" className="flex items-center gap-2.5 rounded-md" aria-label={`${site.name} home`}>
          <BrandMark className="size-9" />
          <span className="text-lg font-semibold tracking-tight">{site.name}</span>
        </Link>
      </header>

      <main id="main-content" className="layout-container flex-1 pt-6 pb-16 sm:pt-10">
        <div className="max-w-3xl space-y-10">
          <div className="space-y-4">
            <h1 className="text-3xl font-semibold tracking-tight text-balance sm:text-4xl">{title}</h1>
            <p className="text-sm text-muted-foreground">Last updated {legal.updated}</p>
            <div className="space-y-3 leading-7">{intro}</div>
          </div>

          <nav aria-label="On this page" className="rounded-xl border bg-muted/40 p-4 sm:p-5">
            <p className="text-sm font-medium">On this page</p>
            <ol className="mt-2 grid list-inside list-decimal gap-x-8 gap-y-1.5 text-sm sm:grid-cols-2">
              {sections.map((section) => (
                <li key={section.id}><a href={`#${section.id}`} className="link-brand">{section.title}</a></li>
              ))}
            </ol>
          </nav>

          {sections.map((section) => (
            <section key={section.id} id={section.id} aria-labelledby={`${section.id}-heading`} className="scroll-mt-6 space-y-3 leading-7">
              <h2 id={`${section.id}-heading`} className="text-xl font-semibold tracking-tight">{section.title}</h2>
              {section.body}
            </section>
          ))}
        </div>
      </main>

      <footer className="border-t">
        <nav aria-label="Legal" className="layout-container flex flex-wrap gap-x-5 gap-y-2 py-6 text-sm text-muted-foreground">
          <Link href="/privacy" className="transition-colors hover:text-foreground">Privacy Policy</Link>
          <Link href="/terms" className="transition-colors hover:text-foreground">Terms of Service</Link>
          <Link href="/opt-out" className="transition-colors hover:text-foreground">Stop emails from {site.name} users</Link>
        </nav>
      </footer>
    </div>
  );
}

export function LegalList({ children }: { children: React.ReactNode }) {
  return <ul className="list-disc space-y-1.5 pl-5">{children}</ul>;
}

/** How to write to us, or an honest line while no address has been set. */
export function LegalContact() {
  return legal.contactEmail ? (
    <p>
      Write to {legal.name} at <a href={`mailto:${legal.contactEmail}`} className="link-brand break-all">{legal.contactEmail}</a>.
    </p>
  ) : (
    <p>{site.name} is still being tested. A contact address will be shown here before it opens to the public.</p>
  );
}
