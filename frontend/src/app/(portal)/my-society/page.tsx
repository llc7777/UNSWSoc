import { MySocieties } from "@/components/applications/MySocieties";
import { PageHeading } from "@/components/shared/PageHeading";

// H18CBANANA-11: an executive's way in to their society's membership applications
export default function MySocietyPage() {
  return (
    <main className="mx-auto flex w-full max-w-3xl flex-col gap-8 px-4 py-8 sm:px-8 md:py-12">
      <PageHeading
        title="My society"
        subtitle="Societies you run as an executive."
      />
      <MySocieties />
    </main>
  );
}
