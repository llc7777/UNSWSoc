import { Suspense } from "react";
import { SocietyDetail } from "@/components/societies/SocietyDetail";

type Params = PageProps<"/societies/[id]">["params"];

// H18CBANANA-9: one society's public page
export default function SocietyPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-5xl flex-col gap-8 px-8 py-8">
      {/* The society ID comes from the URL, so only this part waits for it */}
      <Suspense>
        <Detail params={params} />
      </Suspense>
    </main>
  );
}

async function Detail({ params }: { params: Params }) {
  const { id } = await params;
  return <SocietyDetail societyId={id} />;
}
