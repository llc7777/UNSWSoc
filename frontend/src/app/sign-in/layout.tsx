import { Suspense } from "react";
import { Footer } from "@/components/shared/Footer";
import { Header } from "@/components/shared/Header";

export default function SignInLayout({ children }: LayoutProps<"/sign-in">) {
  return (
    <div className="flex min-h-screen flex-col">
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
