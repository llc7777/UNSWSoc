import { Suspense } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { SimulatedWallet } from "@/components/wallet/SimulatedWallet";

type Params = PageProps<"/simulated-wallet/[requestId]">["params"];

// H18CBANANA-3 test mode (Storyboard 2): opened from the sign-in page instead of a real wallet
export default function SimulatedWalletPage({ params }: { params: Params }) {
  return (
    <main className="mx-auto flex w-full max-w-5xl flex-col gap-8 px-4 py-6 sm:px-8 sm:py-8">
      <AlertBanner variant="test-mode" title="TEST MODE">
        EDU_VC results are simulated for demos and testing. This control never
        appears in production.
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
