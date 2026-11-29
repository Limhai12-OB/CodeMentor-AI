import { SettingsNav } from "@/features/settings/SettingsNav";

/** Settings frame: sub-navigation + section content (SCREEN_SPECIFICATION.md S9). */
export default function SettingsLayout({ children }: LayoutProps<"/settings">) {
  return (
    <div className="mx-auto flex w-full max-w-[1200px] flex-col gap-6 px-4 py-6 sm:px-6 md:flex-row">
      <SettingsNav />
      <div className="min-w-0 flex-1">{children}</div>
    </div>
  );
}
