import { Suspense } from "react";
import { MembershipRenewal } from "@/components/membership/MembershipRenewal";

export default function RenewalPage({
  params,
}: {
  params: Promise<{ societyId: string }>;
}) {
  return (
    <main className="mx-auto flex w-full max-w-7xl flex-col gap-8 px-4 py-8 sm:px-8 md:px-16 md:py-12">
      <Suspense>
        <Renewal params={params} />
      </Suspense>
    </main>
  );
}

async function Renewal({ params }: { params: Promise<{ societyId: string }> }) {
  const { societyId } = await params;
  return <MembershipRenewal key={societyId} societyId={societyId} />;
}
