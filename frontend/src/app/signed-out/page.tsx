import type { Metadata } from "next";
import { Button } from "@/components/shared/Button";
import { StatusIcon } from "@/components/shared/StatusIcons";

export const metadata: Metadata = { title: "Signed out · UNSWSoc" };

// Storyboard 6, "Session invalidated". The session is ended on the server before anyone lands here.
export default function SignedOutPage() {
  return (
    <main className="mx-auto flex w-full max-w-5xl flex-1 flex-col justify-center px-8 py-12">
      <div className="mx-auto flex w-full max-w-lg flex-col items-center gap-4 rounded-lg bg-grey-background px-8 py-12 text-center">
        <StatusIcon variant="success" className="size-16" />
        <h1 className="text-title-3">You have been signed out</h1>
        <p className="text-subheadline text-secondary-text">
          Your session was invalidated on the server. Signing in again needs
          your wallet.
        </p>
        <Button size="large" href="/">
          Sign in again
        </Button>
      </div>
    </main>
  );
}
