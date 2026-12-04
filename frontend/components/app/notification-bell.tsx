"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { BellIcon } from "lucide-react";

import { Button } from "@/components/ui/button";
import { readNotice, reminderNotices, type ReminderNotice } from "@/lib/career-api";
import { formatInZone } from "@/lib/time";

const POLL_MS = 60_000;

/** Due reminders, shown only inside Lumio. */
export function NotificationBell() {
  const [notices, setNotices] = useState<ReminderNotice[]>([]);
  const [open, setOpen] = useState(false);

  const load = useCallback(() => {
    reminderNotices().then(setNotices).catch(() => setNotices([]));
  }, []);
  useEffect(() => {
    const first = setTimeout(load, 0);
    const timer = setInterval(load, POLL_MS);
    return () => {
      clearTimeout(first);
      clearInterval(timer);
    };
  }, [load]);

  async function dismiss(id: string) {
    await readNotice(id).catch(() => undefined);
    load();
  }

  return (
    <div className="relative">
      <Button type="button" variant="ghost" size="sm" aria-expanded={open} aria-label={`Reminders: ${notices.length} due`} onClick={() => setOpen(!open)}>
        <BellIcon aria-hidden="true" />
        {notices.length ? <span className="rounded-full bg-brand px-1.5 text-xs text-brand-foreground">{notices.length}</span> : null}
      </Button>
      {open ? (
        <div className="absolute right-0 z-40 mt-2 w-72 rounded-xl border bg-popover p-3 text-sm shadow-lg">
          {notices.length === 0 ? <p className="text-muted-foreground">No reminders are due.</p> : (
            <ul className="space-y-3">
              {notices.map((notice) => (
                <li key={notice.id} className="space-y-1">
                  <p className="font-medium">{notice.note || "Follow up"}</p>
                  <p className="text-xs text-muted-foreground">{formatInZone(notice.dueAt, notice.timezone)}</p>
                  <div className="flex gap-3 text-xs">
                    <Link className="underline" href="/applications" onClick={() => setOpen(false)}>Open applications</Link>
                    <button type="button" className="underline" onClick={() => void dismiss(notice.id)}>Dismiss</button>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </div>
      ) : null}
    </div>
  );
}
