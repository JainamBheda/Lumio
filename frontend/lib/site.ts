export const site = {
  name: "Lumio",
  description:
    "Privacy-conscious job discovery and application workspace for Indian students and fresh graduates.",
  emptyState: "No jobs, applications, or resume data are loaded yet.",
  developmentNotice:
    "Development preview. Job listings appear only from permitted configured sources or links you add yourself.",
  marketing: {
    eyebrow: "For students and fresh graduates",
    title: "A focused workspace for your first job search.",
    description:
      "Keep permitted job listings, your resume, outreach drafts, and application progress organized in one private workspace.",
    primaryCta: "Open workspace",
    secondaryCta: "See what you can do",
    principlesTitle: "Built around clear boundaries",
    principlesDescription:
      "Lumio shows where information came from and leaves every decision to you.",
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
      label: "Apply Jobs",
      description: "Matches, saved and search",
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
      description: "Emails you approve and send",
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
