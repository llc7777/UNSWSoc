
"use client";
import { useState } from "react";

import { ApiError } from "next/dist/server/api-utils";
import { AlertBanner } from "../shared/AlertBanner";
import { Button } from "../shared/Button";
import { PageHeading } from "../shared/PageHeading";
import { TextTile } from "../shared/TextTile";
import { QRCodeSVG } from "qrcode.react";
import { DetailRow } from "../shared/DetailRow";
import { StatusBadge } from "../shared/StatusBadge";


const REQUESTED_CLAIMS = ["Current enrolment status", "Student number (zID)", "Preferred name"];

export function SignInFlow() {
     const [isSigningIn, setIsSigningIn] = useState(false);

if (isSigningIn) {
    return (
      <div>
        <PageHeading
          className="ml-10 mb-10"
          title="Sign in with your student credential"
          subtitle="Scan the QR code with your UNSW wallet, or open the request on this device."
        />
        <div className="grid items-start gap-12 md:grid-cols-[minmax(0,20rem)_minmax(0,1fr)] ml-10">
          {/* Left: Credential Request Panel */}
          <section className="flex flex-col items-center gap-5 rounded-lg bg-grey-background p-8 text-center">
            <h2 className="text-title-3">Scan with your wallet</h2>
            <div className="rounded-md bg-white p-3">
              <QRCodeSVG value="unswsoc-simulated-wallet:demo" size={240} className="size-60" />
            </div>
            <p className="text-callout text-secondary-text">Or open the request on this device</p>
            <Button variant="secondary">Open credential wallet</Button>
            {/* Static for now; the real countdown comes next */}
            <StatusBadge variant="pending">Request expires in 02:00</StatusBadge>
          </section>

          {/* Right: information requested */}
          <div className="flex max-w-md flex-col gap-3">
            <TextTile title="Information requested" className="self-start">
              Only these three claims are requested. Nothing else in your credential is shared.
            </TextTile>
            {REQUESTED_CLAIMS.map((claim) => (
              <DetailRow key={claim} variant="claim" label={claim} />
            ))}
            <AlertBanner variant="info" title="Your raw credential is never stored">
              Requested by myUNSW Societies and verified through EDU_VC.
            </AlertBanner>
          </div>
        </div>
      </div>
    );
  }

    return <div>
          <PageHeading className="ml-10 mb-10"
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
            <AlertBanner className="w-3/4" variant="info" title="Only current UNSW students can sign in">
                Expired, revoked or unverifiable credentials are refused.
            </AlertBanner>
            <div>
                <Button onClick={() => setIsSigningIn(true)}>Sign in with student credential</Button>
            </div>
          </div>
        </div>
}


