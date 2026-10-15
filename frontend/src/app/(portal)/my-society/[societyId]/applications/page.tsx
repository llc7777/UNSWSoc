import { Suspense } from "react";
import { ApplicationsReview } from "@/components/applications/ApplicationsReview";

type Params = PageProps<"/my-society/[societyId]/applications">["params"];

// H18CBANANA-11 (Storyboard 5): an executive's society page, with its applications and members
export default function ApplicationsPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-7xl flex-col gap-8 px-4 py-8 sm:px-8 md:px-16 md:py-12">
      {/* The society ID comes from the URL, so only this part waits for it */}
      <Suspense>
        <Review params={params} />
      </Suspense>
    </main>
  );
}

async function Review({ params }: { params: Params }) {
  const { societyId } = await params;
  return <ApplicationsReview societyId={societyId} />;
}
