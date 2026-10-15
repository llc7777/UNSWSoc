import { SignInFlow } from "@/components/auth/SignInFlow";

export default function SignInPage() {
  return (
    <main className="mx-auto flex w-full max-w-5xl flex-col gap-8 px-8 py-8">
      <SignInFlow />
    </main>
  );
}
