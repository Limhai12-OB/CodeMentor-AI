"use client";

import { Menu } from "lucide-react";
import { useRef, useState } from "react";
import { Button } from "@/components/ui/button";
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
  SheetTrigger,
} from "@/components/ui/sheet";
import { BrandMark } from "./BrandMark";
import { NavLinks } from "./NavLinks";
import { PRIMARY_NAV, SECONDARY_NAV } from "./navigation";

/** Navigation drawer below 1024 px (INTERACTION_SPECIFICATION.md §2.1). Closes on navigation. */
export function MobileNav() {
  const [open, setOpen] = useState(false);
  // After navigating, focus belongs to the new page heading, not back on the menu button.
  const navigated = useRef(false);
  const navigate = () => {
    navigated.current = true;
    setOpen(false);
  };
  return (
    <Sheet open={open} onOpenChange={setOpen}>
      <SheetTrigger asChild>
        <Button variant="ghost" size="icon" className="lg:hidden" aria-label="Open navigation">
          <Menu aria-hidden="true" />
        </Button>
      </SheetTrigger>
      <SheetContent
        side="left"
        className="w-64 bg-sidebar p-0"
        onCloseAutoFocus={(event) => {
          if (navigated.current) {
            event.preventDefault();
            navigated.current = false;
          }
        }}
      >
        <SheetHeader className="h-12 flex-row items-center gap-2 border-b border-border px-3">
          <BrandMark />
          <SheetTitle className="text-base">CodeMentor</SheetTitle>
          <SheetDescription className="sr-only">Main navigation</SheetDescription>
        </SheetHeader>
        <nav aria-label="Main" className="flex flex-1 flex-col justify-between gap-4 p-2">
          <NavLinks items={PRIMARY_NAV} onNavigate={navigate} />
          <NavLinks items={SECONDARY_NAV} onNavigate={navigate} />
        </nav>
      </SheetContent>
    </Sheet>
  );
}
