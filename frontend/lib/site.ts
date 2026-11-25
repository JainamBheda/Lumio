export const site = {
  name: "Lumio",
  description:
    "Privacy-conscious job discovery and application workspace for Indian students and fresh graduates.",
  emptyState: "No jobs, applications, or resume data are loaded yet.",
  developmentNotice:
    "Development preview only. No account, job, contact, resume, email, or application data is connected.",
  marketing: {
    eyebrow: "Foundation preview",
    title: "A focused workspace for your first job search.",
    description:
      "Lumio is being built as a private place to keep roles, your resume, outreach drafts, and applications organized. This preview shows the responsive shell only; product features and data are not connected yet.",
    primaryCta: "Open workspace",
    secondaryCta: "See what is ready",
    principlesTitle: "Built around clear boundaries",
    principlesDescription:
      "The foundation separates product capabilities into independent modules so each part can be added deliberately.",
    footerNote: "Foundation preview — no product data is shown.",
  },
  appNav: [
    {
      href: "/dashboard",
      label: "Dashboard",
      description: "Workspace overview",
    },
    {
      href: "/jobs",
      label: "Jobs",
      description: "Role discovery and review",
    },
    {
      href: "/resume",
      label: "Resume",
      description: "Private resume workspace",
    },
    {
      href: "/applications",
      label: "Applications",
      description: "Application tracking",
    },
    {
      href: "/outreach",
      label: "Outreach",
      description: "Draft-only conversations",
    },
    {
      href: "/settings",
      label: "Settings",
      description: "Preferences and controls",
    },
  ],
} as const;

export type AppSection = (typeof site.appNav)[number];
