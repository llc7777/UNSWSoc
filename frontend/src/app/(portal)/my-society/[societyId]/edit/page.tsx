import { Suspense } from "react";
import { EditSocietyProfile } from "@/components/societies/EditSocietyProfile";

type Params = PageProps<"/my-society/[societyId]/edit">["params"];

export default function EditSocietyPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-7xl flex-col gap-8 px-4 py-8 sm:px-8 md:px-16 md:py-12">
      <Suspense>
        <Edit params={params} />
      </Suspense>
    </main>
  );
}

async function Edit({ params }: { params: Params }) {
  const { societyId } = await params;
  return <EditSocietyProfile societyId={societyId} />;
}
