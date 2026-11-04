import { Suspense } from "react";
import { SocietyEvents } from "@/components/events/SocietyEvents";

type Params = PageProps<"/my-society/[societyId]/events">["params"];

// H18CBANANA-21: an executive sees their society's active and past events
export default function EventsPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-7xl flex-col gap-8 px-4 py-8 sm:px-8 md:px-16 md:py-12">
      <Suspense>
        <Events params={params} />
      </Suspense>
    </main>
  );
}

async function Events({ params }: { params: Params }) {
  const { societyId } = await params;
  return <SocietyEvents societyId={societyId} />;
}
