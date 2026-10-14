import type { ReactNode } from "react";
import { SignInFlow } from "@/components/auth/SignInFlow";
import { Footer } from "@/components/shared/Footer";
import { Header } from "@/components/shared/Header";
import { PageHeading } from "@/components/shared/PageHeading";
import { TextTile } from "@/components/shared/TextTile";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";

/**
* access at /signin
* Landing page for students to signin 
* 
 */
export default function Home() {
  return (
    <main className="flex min-h-screen w-full flex-col gap-12">
      <Header />
      <PageHeading className="ml-10"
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
          <AlertBanner variant="info" title="Only current UNSW students can sign in">
            Expired, revoked or unverifiable credentials are refused.
          </AlertBanner>
          <div>
            <Button >Sign in with student credential</Button>
          </div>

        </div>

      <Footer className="mt-auto"/>
    </main>
  );
}
