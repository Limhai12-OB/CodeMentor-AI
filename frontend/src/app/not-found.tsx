import { Compass } from "lucide-react";
import Link from "next/link";
import { EmptyState } from "@/components/common/EmptyState";
import { PAGE_HEADING_ATTR } from "@/components/common/PageHeader";
import { Button } from "@/components/ui/button";

export default function NotFound() {
  return (
    <div className="mx-auto w-full max-w-[1200px] px-4 py-10 sm:px-6">
      <h1 {...{ [PAGE_HEADING_ATTR]: "" }} tabIndex={-1} className="sr-only">
        Page not found
      </h1>
      <EmptyState
        icon={Compass}
        title="This page doesn't exist"
        description="The address may be mistyped, or the page was moved."
        action={
          <Button asChild>
            <Link href="/">Go to the dashboard</Link>
          </Button>
        }
      />
    </div>
  );
}
