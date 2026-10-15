import { SignedOutShell } from "@/components/layout/SignedOutShell";

export default function SignInLayout({ children }: LayoutProps<"/sign-in">) {
  return <SignedOutShell>{children}</SignedOutShell>;
}
