import { PageHeading } from "@/components/shared/PageHeading";
import { SocietyDirectory } from "@/components/societies/SocietyDirectory";

// H18CBANANA-9: browse approved societies
export default function SocietiesPage() {
  return (
    <main className="mx-auto flex w-full max-w-5xl flex-col gap-8 px-8 py-8">
      <PageHeading title="Societies" subtitle="Find a UNSW society to join." />
      <SocietyDirectory />
    </main>
  );
}
