import { Suspense } from "react";
import { SocietyVotes } from "@/components/votes/SocietyVotes";

type Params = PageProps<"/my-society/[societyId]/votes">["params"];

// H18CBANANA-26: an executive creates and tracks their society's votes
export default function VotesPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-7xl flex-col gap-8 px-4 py-8 sm:px-8 md:px-16 md:py-12">
      <Suspense>
        <Votes params={params} />
      </Suspense>
    </main>
  );
}

async function Votes({ params }: { params: Params }) {
  const { societyId } = await params;
  return <SocietyVotes societyId={societyId} />;
}
