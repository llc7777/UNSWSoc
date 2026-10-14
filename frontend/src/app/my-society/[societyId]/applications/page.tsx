import { Suspense } from "react";
import { ApplicationsReview } from "@/components/applications/ApplicationsReview";
import { PageHeading } from "@/components/shared/PageHeading";

type Params = PageProps<"/my-society/[societyId]/applications">["params"];

// H18CBANANA-11: an executive reviews their society's membership applications
export default function ApplicationsPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-5xl flex-col gap-8 px-8 py-12">
      <PageHeading
        title="Membership applications"
        subtitle="Approve or reject students who have applied to join your society."
        back={{ href: "/my-society", label: "My society" }}
      />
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
