"use client";

import { useState } from "react";
import { useTheme } from "next-themes";
import { toast } from "sonner";

import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { Textarea } from "@/components/ui/textarea";

const themeOptions = ["system", "light", "dark"] as const;

export function FormPreview() {
  const { theme, setTheme } = useTheme();
  const [reminders, setReminders] = useState(false);

  const selectedTheme = themeOptions.includes(theme as (typeof themeOptions)[number])
    ? (theme as (typeof themeOptions)[number])
    : "system";

  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <Card>
        <CardHeader>
          <CardTitle>Form controls</CardTitle>
          <CardDescription>
            Existing controls follow one focus, spacing, and validation pattern.
            No preference is saved in this preview.
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-5">
          <div className="space-y-2">
            <Label htmlFor="preview-display-name">Display name</Label>
            <Input
              id="preview-display-name"
              disabled
              placeholder="Not connected yet"
              aria-describedby="preview-display-name-help"
            />
            <p id="preview-display-name-help" className="text-xs text-muted-foreground">
              Profile data is not loaded in the foundation preview.
            </p>
          </div>

          <div className="space-y-2">
            <Label htmlFor="preview-theme">Theme</Label>
            <Select
              value={selectedTheme}
              onValueChange={(value) => setTheme(value)}
            >
              <SelectTrigger id="preview-theme" className="w-full">
                <SelectValue placeholder="Select a theme" />
              </SelectTrigger>
              <SelectContent>
                <SelectItem value="system">System</SelectItem>
                <SelectItem value="light">Light</SelectItem>
                <SelectItem value="dark">Dark</SelectItem>
              </SelectContent>
            </Select>
          </div>

          <div className="space-y-2">
            <Label htmlFor="preview-note">Private note</Label>
            <Textarea
              id="preview-note"
              disabled
              placeholder="Notes are not connected yet"
              rows={3}
            />
          </div>

          <div className="flex items-center justify-between gap-4 rounded-lg border p-3">
            <div className="space-y-1">
              <Label htmlFor="preview-reminders">Reminder notifications</Label>
              <p className="text-xs text-muted-foreground">Preview only</p>
            </div>
            <Switch
              id="preview-reminders"
              checked={reminders}
              onCheckedChange={(checked) => {
                setReminders(checked);
                toast.info("Switch changed locally", {
                  description: "Nothing was saved in this preview.",
                });
              }}
            />
          </div>

          <div className="flex items-center gap-2">
            <Checkbox id="preview-acknowledgement" />
            <Label htmlFor="preview-acknowledgement">
              I understand this is a development preview
            </Label>
          </div>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Buttons and toasts</CardTitle>
          <CardDescription>
            Actions use consistent variants and announce results without
            revealing internal error details.
          </CardDescription>
        </CardHeader>
        <CardContent className="flex flex-wrap items-start gap-2">
          <Button
            onClick={() =>
              toast.success("Toast pattern ready", {
                description: "No product data was saved.",
              })
            }
          >
            Success toast
          </Button>
          <Button
            variant="outline"
            onClick={() =>
              toast.error("Preview error", {
                description: "A fixed, client-safe message is shown.",
              })
            }
          >
            Error toast
          </Button>
          <Button variant="secondary" disabled>
            Disabled action
          </Button>
          <Button variant="ghost" disabled>
            Ghost action
          </Button>
          <Button variant="destructive" disabled>
            Destructive action
          </Button>
          <Button variant="link" disabled>
            Link action
          </Button>
        </CardContent>
        <CardFooter>
          <p className="text-xs text-muted-foreground">
            Toasts are mounted once in the root layout.
          </p>
        </CardFooter>
      </Card>
    </div>
  );
}
