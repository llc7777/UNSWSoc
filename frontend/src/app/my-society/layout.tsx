import { Suspense } from "react";
import { Footer } from "@/components/shared/Footer";
import { Header } from "@/components/shared/Header";

// Every My Society screen has the yellow header (My Society tab active) and footer
export default function MySocietyLayout({
  children,
}: LayoutProps<"/my-society">) {
  return (
    <div className="flex min-h-screen flex-col">
      {/* The header reads the URL to highlight its tab, so it waits for it; the fallback keeps its height */}
      <Suspense
        fallback={<div className="h-18 border-b border-border-grey bg-white" />}
      >
        <Header role="executive" />
      </Suspense>
      <div className="flex flex-1 flex-col">{children}</div>
      <Footer />
    </div>
  );
}
