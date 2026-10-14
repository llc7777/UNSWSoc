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
      <SignInFlow />
      <Footer className="mt-auto"/>
    </main>
  );
}
