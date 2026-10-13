import { Suspense } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { PageHeading } from "@/components/shared/PageHeading";
import { SimulatedWallet } from "@/components/wallet/SimulatedWallet";

type Params = PageProps<"/simulated-wallet/[requestId]">["params"];

// H18CBANANA-3 test mode: open from the sign-in screen's wallet link instead of a real wallet
export default function SimulatedWalletPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-xl flex-col gap-8 px-8 py-12">
      <PageHeading
        title="Simulated wallet"
        subtitle="Answer UNSWSoc's credential request as a student's wallet would."
      />
      <AlertBanner variant="test-mode" title="Test mode">
        No real credential is checked. Every result is labelled as simulated.
      </AlertBanner>
      {/* The request ID comes from the URL, so only this part waits for it */}
      <Suspense>
        <Wallet params={params} />
      </Suspense>
    </main>
  );
}

async function Wallet({ params }: { params: Params }) {
  const { requestId } = await params;
  return <SimulatedWallet requestId={requestId} />;
}
