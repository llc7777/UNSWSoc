import { SocietyReview } from "@/components/admin/SocietyReview";
import { RoleGate } from "@/components/layout/RoleGate";

export default function AdminPage() {
  return (
    <main className="mx-auto flex w-full max-w-5xl flex-col gap-8 px-8 py-8">
      <RoleGate allow={["ADMIN"]}>
        <SocietyReview />
      </RoleGate>
    </main>
  );
}
