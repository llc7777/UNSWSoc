import { Button } from "@/components/shared/Button";

export default function Home() {
  return (
    <main className="mx-auto flex w-full max-w-3xl flex-1 flex-col justify-center gap-6 px-6 py-16">
      <h1 className="text-4xl font-semibold">UNSWSoc</h1>
      <p className="text-lg text-neutral-600">
        Find, join and manage UNSW societies with your student credential.
      </p>
      <Button href="/sign-in" size="large" className="self-start">
        Sign in
      </Button>
    </main>
  );
}
