import type { ReactNode } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { DetailRow } from "@/components/shared/DetailRow";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { FilterChip } from "@/components/shared/FilterChip";
import { Footer } from "@/components/shared/Footer";
import { Header } from "@/components/shared/Header";
import {
  SearchField,
  SelectField,
  TextAreaField,
  TextField,
} from "@/components/shared/InputField";
import { PageHeading } from "@/components/shared/PageHeading";
import { PageTab } from "@/components/shared/PageTab";
import { RadioOption } from "@/components/shared/RadioOption";
import { SocietyCard } from "@/components/shared/SocietyCard";
import {
  StatusBadge,
  type StatusBadgeVariant,
} from "@/components/shared/StatusBadge";
import {
  StatusIcon,
  type StatusIconVariant,
} from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { TextTile } from "@/components/shared/TextTile";

const badgeVariants: StatusBadgeVariant[] = [
  "pending",
  "approved",
  "active",
  "verified",
  "rejected",
  "expired",
  "revoked",
  "info",
  "required",
  "simulated",
  "neutral",
];

const iconVariants: StatusIconVariant[] = [
  "success",
  "error",
  "warning",
  "info",
  "loading",
];

// One titled block per component on this page
function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-4">
      <h2 className="text-title-3">{title}</h2>
      {children}
    </section>
  );
}

/**
 * Showcase of every shared component and its variants, at /ui.
 * Use it to check components against Figma and to copy usage examples.
 */
export default function UiPage() {
  return (
    <main className="mx-auto flex max-w-6xl flex-col gap-12 p-4 sm:p-8">
      <PageHeading
        title="Shared UI"
        subtitle="Every shared component and its variants, matching the Figma Components page."
      />

      <Section title="Header">
        <Header />
        <Header
          role="student"
          user={{ name: "Alex N.", roleLabel: "Student" }}
        />
        <Header
          role="executive"
          user={{ name: "Adrian S.", roleLabel: "Executive" }}
        />
        <Header role="admin" user={{ name: "Sam T.", roleLabel: "Admin" }} />
      </Section>

      <Section title="Footer">
        <Footer />
      </Section>

      <Section title="PageHeading">
        <PageHeading
          title="Societies"
          subtitle="Browse Active societies and apply to join."
        />
        <PageHeading
          title="UNSW Robotics Society"
          subtitle="Engineering"
          back={{ href: "/ui", label: "All societies" }}
        />
      </Section>

      <Section title="Button">
        <div className="flex flex-wrap items-center gap-3">
          <Button>Primary</Button>
          <Button variant="secondary">Secondary</Button>
          <Button variant="outline">Outline</Button>
          <Button variant="destructive">Destructive</Button>
          <Button disabled>Disabled</Button>
          <Button variant="outline" href="/ui">
            As a link
          </Button>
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
      </Section>

      <Section title="StatusBadge">
        <div className="flex flex-wrap gap-2">
          {badgeVariants.map((variant) => (
            <StatusBadge key={variant} variant={variant} />
          ))}
          <StatusBadge variant="active">Active until 31 Dec</StatusBadge>
        </div>
      </Section>

      <Section title="StatusIcon">
        <div className="flex flex-wrap gap-6">
          {iconVariants.map((variant) => (
            <StatusIcon key={variant} variant={variant} />
          ))}
        </div>
      </Section>

      <Section title="AlertBanner">
        <AlertBanner variant="success" title="Application submitted">
          The executives will review it. Track it on your dashboard.
        </AlertBanner>
        <AlertBanner variant="error" title="Sign-in refused">
          Your student credential has expired. No session was created.
        </AlertBanner>
        <AlertBanner variant="warning" title="Request expires soon">
          This sign-in request expires in 30 seconds.
        </AlertBanner>
        <AlertBanner variant="info" title="Only Active societies are listed">
          Pending and rejected societies are hidden from the directory.
        </AlertBanner>
        <AlertBanner variant="test-mode" title="TEST MODE">
          EDU_VC results are simulated for demos and testing. Never shown in
          production.
        </AlertBanner>
      </Section>

      <Section title="TextTile">
        <div className="grid grid-cols-1 gap-6 sm:grid-cols-3">
          <TextTile>A short note with body text only.</TextTile>
          <TextTile title="About">
            Founded in 2015, we build robots for fun and competition.
          </TextTile>
          <TextTile title="Summary" subtitle="Semester 2">
            32 members, 4 events and 2 votes this term.
          </TextTile>
        </div>
      </Section>

      <Section title="SocietyCard">
        <div className="grid grid-cols-1 gap-6 sm:grid-cols-3">
          <SocietyCard
            name="UNSW Robotics Society"
            category="Engineering"
            description="Build and compete with robots, from line-followers to autonomous drones. All skill levels welcome."
            href="/ui"
          />
          <SocietyCard
            name="UNSW Robotics Society"
            category="Engineering"
            description="Build and compete with robots, from line-followers to autonomous drones. All skill levels welcome."
            href="/ui"
            membership="pending"
          />
          <SocietyCard
            name="UNSW Robotics Society"
            category="Engineering"
            description="Build and compete with robots, from line-followers to autonomous drones. All skill levels welcome."
            href="/ui"
            membership="member"
          />
        </div>
      </Section>

      <Section title="Table">
        <Table
          columns={[
            { header: "Society", className: "w-2/5" },
            { header: "Applied" },
            { header: "Status" },
          ]}
          rows={[
            {
              id: "1",
              cells: [
                "UNSW Robotics Society",
                "2 Oct 2026",
                <StatusBadge key="status" variant="pending" />,
              ],
            },
            {
              id: "2",
              cells: [
                "UNSW Chess Club",
                "28 Sep 2026",
                <StatusBadge key="status" variant="approved" />,
              ],
            },
          ]}
        />
      </Section>

      <Section title="DetailRow">
        <div className="flex max-w-140 flex-col gap-2">
          <DetailRow variant="claim" label="Current enrolment status" />
          <DetailRow
            variant="key-value"
            label="Student number"
            value="z5123456"
          />
          <DetailRow variant="role" label="President" value="Elected · 2026" />
        </div>
      </Section>

      <Section title="InputField">
        <div className="grid max-w-4xl grid-cols-1 gap-6 sm:grid-cols-2">
          <TextField
            label="Society name"
            placeholder="UNSW Hiking Club"
            helper="Must be unique across the portal."
          />
          <TextField
            label="Society name"
            defaultValue="UNSW Hiking Club"
            error="A society named “UNSW Hiking Club” already exists."
          />
          <TextAreaField
            label="Description"
            placeholder="What does your society do?"
            helper="Up to 500 characters."
          />
          <SelectField
            label="Category"
            placeholder="Choose a category"
            defaultValue=""
            helper="Used for directory filters."
            options={[
              { value: "engineering", label: "Engineering" },
              { value: "sport", label: "Sport & Outdoors" },
              { value: "arts", label: "Arts" },
            ]}
          />
          <SearchField
            label="Search societies"
            placeholder="Search by name"
            helper="Only Active societies are shown."
          />
          <TextField label="Disabled" defaultValue="Can't edit this" disabled />
        </div>
      </Section>

      <Section title="Dialog">
        <div className="flex flex-wrap gap-3">
          <Dialog
            trigger={<Button>Open confirm dialog</Button>}
            title="Approve UNSW Hiking Club?"
            description="The society becomes Active and publicly listed, and the requester becomes its President."
            actions={
              <>
                <DialogClose asChild>
                  <Button variant="outline">Cancel</Button>
                </DialogClose>
                <DialogClose asChild>
                  <Button>Approve</Button>
                </DialogClose>
              </>
            }
          />
          <Dialog
            trigger={<Button variant="destructive">Open reject dialog</Button>}
            title="Reject this request?"
            description="The requester will see this reason on their dashboard."
            actions={
              <>
                <DialogClose asChild>
                  <Button variant="outline">Cancel</Button>
                </DialogClose>
                <DialogClose asChild>
                  <Button variant="destructive">Reject request</Button>
                </DialogClose>
              </>
            }
          >
            <TextAreaField
              label="Reason (required)"
              helper="Shown to the requester."
              required
            />
          </Dialog>
        </div>
      </Section>

      <Section title="FilterChip">
        <div className="flex flex-wrap gap-2">
          <FilterChip selected>Engineering</FilterChip>
          <FilterChip>Sport &amp; Outdoors</FilterChip>
          <FilterChip>Arts</FilterChip>
        </div>
      </Section>

      <Section title="PageTab">
        <div className="flex items-end">
          <PageTab selected count={3}>
            Applications
          </PageTab>
          <PageTab>Members</PageTab>
          <PageTab>Details</PageTab>
        </div>
      </Section>

      <Section title="RadioOption">
        <div className="flex max-w-105 flex-col gap-2">
          <RadioOption name="outcome" value="valid" defaultChecked>
            Valid credential
          </RadioOption>
          <RadioOption name="outcome" value="expired">
            Expired credential
          </RadioOption>
        </div>
      </Section>
    </main>
  );
}
