import { Suspense } from "react";
import { EditEvent } from "@/components/events/EditEvent";

type Params =
  PageProps<"/my-society/[societyId]/events/[eventId]/edit">["params"];

// H18CBANANA-21: an executive edits one of their society's events
export default function EditEventPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-7xl flex-col gap-8 px-4 py-8 sm:px-8 md:px-16 md:py-12">
      <Suspense>
        <Edit params={params} />
      </Suspense>
    </main>
  );
}

async function Edit({ params }: { params: Params }) {
  const { societyId, eventId } = await params;
  return <EditEvent societyId={societyId} eventId={eventId} />;
}
