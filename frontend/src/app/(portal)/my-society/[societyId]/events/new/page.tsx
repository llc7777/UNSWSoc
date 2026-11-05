import { Suspense } from "react";
import { CreateEvent } from "@/components/events/CreateEvent";

type Params = PageProps<"/my-society/[societyId]/events/new">["params"];

// H18CBANANA-21: an executive creates an event for their society
export default function CreateEventPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-7xl flex-col gap-8 px-4 py-8 sm:px-8 md:px-16 md:py-12">
      <Suspense>
        <Create params={params} />
      </Suspense>
    </main>
  );
}

async function Create({ params }: { params: Params }) {
  const { societyId } = await params;
  return <CreateEvent societyId={societyId} />;
}
