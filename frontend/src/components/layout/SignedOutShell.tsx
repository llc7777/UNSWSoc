import { Suspense, type ReactNode } from "react";
import { Footer } from "@/components/shared/Footer";
import { Header } from "@/components/shared/Header";

/** Signed-out layout shared by / and /sign-in: plain header, page content, footer. */
export function SignedOutShell({ children }: { children: ReactNode }) {
  return (
    <div className="flex min-h-screen flex-col">
      {/* The header reads the URL to highlight its tab, so it waits for it; the fallback keeps its height */}
      <Suspense
        fallback={<div className="h-18 border-b border-border-grey bg-white" />}
      >
        <Header role="signed-out" />
      </Suspense>
      <div className="flex flex-1 flex-col">{children}</div>
      <Footer />
    </div>
  );
}
