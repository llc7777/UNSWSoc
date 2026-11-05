import { Suspense } from "react";
import { AttendanceExport } from "@/components/events/AttendanceExport";

type Params =
  PageProps<"/my-society/[societyId]/events/[eventId]/attendance">["params"];

// An executive exports an ended event's verified attendance for an Arc grant application
export default function AttendanceExportPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-7xl flex-col gap-8 px-4 py-8 sm:px-8 md:px-16 md:py-12">
      <Suspense>
        <Export params={params} />
      </Suspense>
    </main>
  );
}

async function Export({ params }: { params: Params }) {
  const { societyId, eventId } = await params;
  return <AttendanceExport societyId={societyId} eventId={eventId} />;
}
