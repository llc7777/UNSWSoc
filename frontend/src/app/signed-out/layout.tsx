import { SignedOutShell } from "@/components/layout/SignedOutShell";

export default function SignedOutLayout({
  children,
}: LayoutProps<"/signed-out">) {
  return <SignedOutShell>{children}</SignedOutShell>;
}
