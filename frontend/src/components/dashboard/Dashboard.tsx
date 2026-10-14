"use client";

import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { PageHeading } from "@/components/shared/PageHeading";
import { roleLabelFor, useAuth } from "@/lib/auth";

/** Landing page after sign-in. Stories add their own sections here. */
export function Dashboard() {
  const { me } = useAuth();
  if (me === null) {
    return null;
  }
  return (
    <>
      <PageHeading
        title="Dashboard"
        subtitle="Your societies, applications and events."
      />
      <AlertBanner
        variant="success"
        title={`Signed in as ${roleLabelFor(me.roles)}`}
      >
        Your student credential was verified.
      </AlertBanner>
      <Button
        variant="secondary"
        href="/societies/request"
        className="self-start"
      >
        Request a new society
      </Button>
    </>
  );
}



