import { Suspense } from "react";
import { EventDetail } from "@/components/events/EventDetail";

type Params = PageProps<"/societies/[id]/events/[eventId]">["params"];

// H18CBANANA-21 and H18CBANANA-22: one event of a society, where an eligible student registers
export default function EventPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-5xl flex-col gap-8 px-8 py-8">
      <Suspense>
        <Detail params={params} />
      </Suspense>
    </main>
  );
}

async function Detail({ params }: { params: Params }) {
  const { id, eventId } = await params;
  return <EventDetail societyId={id} eventId={eventId} />;
}
