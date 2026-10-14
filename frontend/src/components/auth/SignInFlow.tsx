
"use client";
import { useState, useEffect } from "react";

import { ApiError } from "next/dist/server/api-utils";
import { AlertBanner } from "../shared/AlertBanner";
import { Button } from "../shared/Button";
import { PageHeading } from "../shared/PageHeading";
import { TextTile } from "../shared/TextTile";
import { QRCodeSVG } from "qrcode.react";
import { DetailRow } from "../shared/DetailRow";
import { StatusBadge } from "../shared/StatusBadge";
import { StatusIcon } from "../shared/StatusIcons";


const REQUESTED_CLAIMS = ["Current enrolment status", "Student number (zID)", "Preferred name"];
const COUNTDOWN = 5;

type Screen = "landing" | "signing-in" | "expired";

function formatTime(totalSeconds: number) {
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return `${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
}

export function SignInFlow() {
     const [screen, setScreen] = useState<Screen>("landing");
     const [secondsLeft, setSecondsLeft] = useState(COUNTDOWN);

    function startSignIn() {
        setSecondsLeft(COUNTDOWN);
        setScreen("signing-in");
    }

    useEffect(() => {
    if (screen !== "signing-in") return;

    let left = COUNTDOWN;
    const timer = setInterval(() => {
      left -= 1;
      setSecondsLeft(left);
      if (left <= 0) {
        clearInterval(timer);
        setScreen("expired");
      }
    }, 1000);

    // Cleanup: stop the timer if we leave the screen before it finishes.
    return () => clearInterval(timer);
  }, [screen]);

    if (screen === "expired") {
    return (
      <section className="mx-auto mt-16 flex w-full max-w-xl flex-col items-center gap-6 rounded-lg bg-grey-background p-12 text-center">
        <StatusIcon variant="warning" className="size-14" />
        <h2 className="text-title-3">This sign-in request has expired</h2>
        <p className="text-callout text-secondary-text">
          Requests are valid for {COUNTDOWN} seconds. Nothing was shared and no session was created.
        </p>
        <Button onClick={() => setScreen("landing")}>Start again</Button>
      </section>
    );
  }

    if (screen === "signing-in") {
        return (
        <div>
            <PageHeading
            className="ml-10 mb-6"
            title="Sign in with your student credential"
            subtitle="Scan the QR code with your UNSW wallet, or open the request on this device."
            />
            <div className="grid items-start gap-10 md:grid-cols-[minmax(0,17rem)_minmax(0,1fr)] ml-10">
            {/* Left: Credential Request Panel */}
            <section className="flex flex-col items-center gap-5 rounded-lg bg-grey-background p-6 text-center">
                <h2 className="text-title-3">Scan with your wallet</h2>
                <div className="rounded-md bg-white p-2">
                <QRCodeSVG value="unswsoc-simulated-wallet:demo" size={200} className="size-44" />
                </div>
                <p className="text-callout text-secondary-text">Or open the request on this device</p>
                <Button variant="secondary">Open credential wallet</Button>
                {/* Static for now; the real countdown comes next */}
                <StatusBadge variant="pending">Request expires in {formatTime(secondsLeft)}</StatusBadge>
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
                <Button onClick={() => setScreen("signing-in")}>Sign in with student credential</Button>
            </div>
          </div>
        </div>
}


