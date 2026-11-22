import { Suspense } from "react";
import { EventCheckIn } from "@/components/events/EventCheckIn";

type Params = Promise<{ societyId: string }>;

export default function EventCheckInPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-7xl flex-col gap-8 px-4 py-8 sm:px-8 md:px-16 md:py-12">
      <Suspense>
        <CheckIn params={params} />
      </Suspense>
    </main>
  );
}

async function CheckIn({ params }: { params: Params }) {
  const { societyId } = await params;
  return <EventCheckIn key={societyId} societyId={societyId} />;
}
