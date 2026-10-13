import { Button } from "@/components/shared/Button";

export default function UiPage() {
  return (
    <main className="mx-auto flex max-w-5xl flex-col gap-10 p-8">
      <h1 className="text-title-1">Shared UI</h1>

      <section className="flex flex-col gap-4">
        <h2 className="text-title-3">Button</h2>

        <div className="flex flex-wrap items-center gap-3">
          <Button>Primary</Button>
          <Button variant="secondary">Secondary</Button>
          <Button variant="outline">Outline</Button>
          <Button variant="destructive">Destructive</Button>
        </div>

        <div className="flex flex-wrap items-center gap-3">
          <Button size="large">Primary large</Button>
          <Button variant="secondary" size="large">
            Secondary large
          </Button>
          <Button variant="outline" size="large">
            Outline large
          </Button>
          <Button variant="destructive" size="large">
            Destructive large
          </Button>
        </div>

        <div className="flex flex-wrap items-center gap-3">
          <Button disabled>Disabled</Button>
          <Button variant="outline" href="/">
            As a link
          </Button>
        </div>
      </section>
    </main>
  );
}
