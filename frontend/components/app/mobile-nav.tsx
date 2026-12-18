"use client";

import { useState } from "react";
import { MenuIcon } from "lucide-react";

import { AppNav } from "@/components/app/app-nav";
import { Button } from "@/components/ui/button";
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetFooter,
  SheetHeader,
  SheetTitle,
  SheetTrigger,
} from "@/components/ui/sheet";

export function MobileNav() {
  const [open, setOpen] = useState(false);

  return (
    <Sheet open={open} onOpenChange={setOpen}>
      <SheetTrigger asChild>
        <Button
          type="button"
          variant="ghost"
          size="icon-sm"
          aria-label="Open workspace navigation"
        >
          <MenuIcon aria-hidden="true" />
        </Button>
      </SheetTrigger>
      <SheetContent side="left" className="dark w-[min(20rem,85vw)] bg-sidebar p-0 text-sidebar-foreground">
        <SheetHeader className="border-b p-4">
          <SheetTitle>Workspace navigation</SheetTitle>
          <SheetDescription>
            Move between your workspace sections.
          </SheetDescription>
        </SheetHeader>
        <div className="flex-1 overflow-y-auto p-3">
          <AppNav onNavigate={() => setOpen(false)} />
        </div>
        <SheetFooter className="border-t p-4">
          <p className="text-xs leading-5 text-muted-foreground">
            Emails go out only when you click Send. Review each source before applying.
          </p>
        </SheetFooter>
      </SheetContent>
    </Sheet>
  );
}
