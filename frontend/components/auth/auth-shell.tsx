import Link from "next/link";
import {
  BellIcon,
  FileTextIcon,
  ListChecksIcon,
  SearchIcon,
  SparklesIcon,
} from "lucide-react";

const highlights = [
  { label: "Search roles", icon: SearchIcon },
  { label: "Check eligibility", icon: ListChecksIcon },
  { label: "Review resume", icon: FileTextIcon },
  { label: "Set reminders", icon: BellIcon },
] as const;

/**
 * Layout for the signed-out pages. Phones show the form as a card. From tablet
 * width up, the screen splits into a brand panel and the form.
 */
export function AuthShell({
  heading,
  children,
}: {
  heading: string;
  children: React.ReactNode;
}) {
  return (
    <main id="main-content" className="auth-shell flex-1">
      <h1 className="sr-only">{heading}</h1>

      <aside className="auth-showcase" aria-label="About Lumio">
        <Link href="/" className="auth-showcase-logo" aria-label="Lumio home">
          <span className="auth-wordmark-mark" aria-hidden="true">
            <SparklesIcon className="size-5" />
          </span>
          <span>Lumio</span>
        </Link>

        <div className="auth-showcase-art" aria-hidden="true">
          <span className="auth-ring auth-ring-outer" />
          <span className="auth-ring auth-ring-inner" />
          <span className="auth-orb">
            <SparklesIcon />
          </span>
          {highlights.map(({ label, icon: Icon }) => (
            <span key={label} className="auth-chip">
              <Icon className="size-4" />
              {label}
            </span>
          ))}
        </div>

        <div className="space-y-3">
          <p className="auth-showcase-title">Light up your first job search.</p>
          <p className="max-w-md text-sm leading-6 opacity-80 lg:text-base lg:leading-7">
            Find roles, check your fit and track every application in one private workspace.
          </p>
        </div>
      </aside>

      <div className="auth-panel">{children}</div>
    </main>
  );
}
