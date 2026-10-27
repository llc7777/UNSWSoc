import type { Metadata } from "next";
import { Jost } from "next/font/google";
import { AccountSuspendedDialog } from "@/components/auth/AccountSuspendedDialog";
import { AuthProvider } from "@/lib/auth";
import "./globals.css";

const jost = Jost({
  variable: "--font-jost",
  subsets: ["latin"],
});

export const metadata: Metadata = {
  title: "UNSWSoc",
  description: "Find, join and manage UNSW societies.",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en" className={`${jost.variable} h-full antialiased`}>
      <body className="min-h-full flex flex-col">
        <AuthProvider>
          {children}
          <AccountSuspendedDialog />
        </AuthProvider>
      </body>
    </html>
  );
}
