export const site = {
  name: "Pentalamp",
  description:
    "Privacy-conscious job discovery and application workspace for Indian students and fresh graduates.",
  emptyState: "No jobs, applications, or resume data are loaded yet.",
  developmentNotice:
    "Development preview. Job listings appear only from permitted configured sources or links you add yourself.",
  marketing: {
    eyebrow: "Free for students and fresh graduates in India",
    title: "Light up your first job search.",
    description:
      "Find roles that fit your CV, see exactly why they fit, and write to the employers who are hiring. All from one private workspace.",
    primaryCta: "Create your free account",
    secondaryCta: "See how it works",
    principlesTitle: "You stay in charge",
    principlesDescription:
      "Pentalamp shows where information came from and leaves every decision to you.",
    footerNote: "Listings retain their source attribution. Drafts stay under your control.",
  },
  appNav: [
    {
      href: "/jobs",
      label: "Apply Jobs",
      description: "Matches, saved and search",
    },
    {
      href: "/dashboard",
      label: "Dashboard",
      description: "Workspace overview",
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
