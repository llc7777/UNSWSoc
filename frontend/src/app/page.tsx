import { Landing } from "@/components/auth/Landing";
import { SignedOutShell } from "@/components/layout/SignedOutShell";

/** Landing page for students to sign in. Same layout as /sign-in. */
export default function Home() {
  return (
    <SignedOutShell>
      <main className="mx-auto flex w-full max-w-5xl flex-col gap-8 px-8 py-8">
        <Landing />
      </main>
    </SignedOutShell>
  );
}
