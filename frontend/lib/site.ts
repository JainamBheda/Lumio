export const site = {
  name: "Lumio",
  description:
    "Privacy-conscious job discovery and application workspace for Indian students and fresh graduates.",
  emptyState: "No jobs, applications, or resume data are loaded yet.",
  developmentNotice:
    "Development preview. Job listings appear only from permitted configured sources or links you add yourself.",
  marketing: {
    eyebrow: "Foundation preview",
    title: "A focused workspace for your first job search.",
    description:
      "Keep permitted job listings, your resume, outreach drafts, and application progress organized in one private workspace.",
    primaryCta: "Open workspace",
    secondaryCta: "See what is ready",
    principlesTitle: "Built around clear boundaries",
    principlesDescription:
      "The foundation separates product capabilities into independent modules so each part can be added deliberately.",
    footerNote: "Listings retain their source attribution. Drafts stay under your control.",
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
    {
      href: "/admin",
      label: "Admin",
      description: "Source health and beta metrics",
    },
  ],
} as const;

export type AppSection = (typeof site.appNav)[number];
