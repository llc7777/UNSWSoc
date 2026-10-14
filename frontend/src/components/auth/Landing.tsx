"use client";

import { useEffect } from "react";
import { useRouter } from "next/navigation";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { PageHeading } from "@/components/shared/PageHeading";
import { TextTile } from "@/components/shared/TextTile";
import { useAuth } from "@/lib/auth";

/**
 * Landing page at / (H18CBANANA-4): explains sign-in; the button goes to /sign-in,
 * which starts the request. Signed-out users and sign-out both land here.
 */
export function Landing() {
  const router = useRouter();
  const { me } = useAuth();

  // Already signed in: skip the landing page
  useEffect(() => {
    if (me !== null) {
      router.replace("/dashboard");
    }
  }, [me, router]);

  return (
    <div>
      <PageHeading
        className="ml-10 mb-10"
        title="Welcome to myUNSW Societies"
        subtitle="Find, join and run student societies. Sign in with the student credential in your UNSW wallet"
      />
      <div className="grid items-start gap-x-10 gap-y-8 md:grid-cols-[minmax(0,22rem)_1fr] ml-10">
        <TextTile title="How sign-in works" subtitle="No username or password">
          <ol className="list-inside list-decimal">
            <li>Choose Sign in.</li>
            <li>Scan the QR code with your UNSW wallet.</li>
            <li>Share only the claims requested.</li>
          </ol>
        </TextTile>
        <AlertBanner
          className="w-3/4"
          variant="info"
          title="Only current UNSW students can sign in"
        >
          Expired, revoked or unverifiable credentials are refused.
        </AlertBanner>
        <div>
          <Button href="/sign-in">Sign in with student credential</Button>
        </div>
      </div>
    </div>
  );
}
