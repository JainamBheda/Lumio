"use client";

import { useEffect, useState } from "react";
import { useTheme } from "next-themes";
import { MonitorIcon, MoonIcon, SunIcon } from "lucide-react";

import { Button } from "@/components/ui/button";

const themes = ["system", "light", "dark"] as const;
type ThemeChoice = (typeof themes)[number];

const labels: Record<ThemeChoice, string> = {
  system: "System theme",
  light: "Light theme",
  dark: "Dark theme",
};

function ThemeIcon({ theme }: { theme: ThemeChoice }) {
  if (theme === "light") {
    return <SunIcon aria-hidden="true" />;
  }
  if (theme === "dark") {
    return <MoonIcon aria-hidden="true" />;
  }
  return <MonitorIcon aria-hidden="true" />;
}

export function ThemeToggle() {
  const { theme, setTheme } = useTheme();
  const [mounted, setMounted] = useState(false);

  useEffect(() => {
    setMounted(true);
  }, []);

  const current: ThemeChoice =
    mounted && themes.includes(theme as ThemeChoice)
      ? (theme as ThemeChoice)
      : "system";
  const next = themes[(themes.indexOf(current) + 1) % themes.length];

  return (
    <Button
      type="button"
      variant="ghost"
      size="icon-sm"
      aria-label={`${labels[current]}. Switch to ${labels[next].toLowerCase()}`}
      onClick={() => setTheme(next)}
    >
      <ThemeIcon theme={current} />
    </Button>
  );
}
