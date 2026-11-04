import { Suspense } from "react";
import { MembershipProof } from "@/components/membership/MembershipProof";

type Params = PageProps<"/my-society/[societyId]/membership-proof">["params"];

export default function MembershipProofPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-7xl flex-col gap-8 px-4 py-8 sm:px-8 md:px-16 md:py-12">
      <Suspense>
        <Proof params={params} />
      </Suspense>
    </main>
  );
}

async function Proof({ params }: { params: Params }) {
  const { societyId } = await params;
  return <MembershipProof key={societyId} societyId={societyId} />;
}
