import { cookies } from "next/headers";
import { AccountApp } from "../account-app";
export const metadata = { title: "Merchant wallet · FingerPay" };
export default async function MerchantPage({ searchParams }: { searchParams: Promise<{ signup?: string }> }) {
  const hasSession = (await cookies()).getAll().some((c) => c.name.startsWith("sb-"));
  return <AccountApp accountType="merchant" signup={(await searchParams).signup === "1"} hasSession={hasSession} />;
}
