import { cookies } from "next/headers";
import { AccountApp } from "../account-app";
export const metadata = { title: "Customer wallet · FingerPay" };
export default async function CustomerPage({ searchParams }: { searchParams: Promise<{ signup?: string }> }) {
  const hasSession = (await cookies()).getAll().some((c) => c.name.startsWith("sb-"));
  return <AccountApp accountType="customer" signup={(await searchParams).signup === "1"} hasSession={hasSession} />;
}
