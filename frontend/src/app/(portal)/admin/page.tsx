import { SocietyReview } from "@/components/admin/SocietyReview";
import { SocietySuspensions } from "@/components/admin/SocietySuspensions";
import { RoleGate } from "@/components/layout/RoleGate";

export default function AdminPage() {
  return (
    <main className="mx-auto flex w-full max-w-5xl flex-col gap-16 px-8 py-8">
      <RoleGate allow={["ADMIN"]}>
        <SocietyReview />
        <SocietySuspensions />
      </RoleGate>
    </main>
  );
}
