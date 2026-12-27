// Small shared pieces of the wallet screens. Money stays an exact decimal string; math is in bigint paisa.
import type { WalletAction } from "@/lib/fp/signup";

export const spring = { type: "spring", duration: 0.44, bounce: 0.16 } as const;

/** "1234.5" -> 123450n. Accepts what the keypad can produce, e.g. "" or "12.". */
export function paisa(value: string): bigint {
  const [whole, cents = ""] = value.replace("-", "").split(".");
  const p = BigInt(whole || "0") * 100n + BigInt(cents.padEnd(2, "0"));
  return value.startsWith("-") ? -p : p;
}

/** Unsigned, grouped, two decimals: "-1234.5" -> "1,234.50". */
export function fmt(value: string | bigint): string {
  const p = typeof value === "bigint" ? value : paisa(value);
  const a = p < 0n ? -p : p;
  return `${(a / 100n).toString().replace(/\B(?=(\d{3})+(?!\d))/g, ",")}.${(a % 100n).toString().padStart(2, "0")}`;
}

/** What pressing a keypad key does to the amount being typed. */
export function press(value: string, key: string): string {
  if (key === "back") return value.slice(0, -1);
  if (key === ".") return value.includes(".") ? value : `${value || "0"}.`;
  const next = value === "0" ? key : value + key;
  return /^\d{1,6}(?:\.\d{0,2})?$/.test(next) ? next : value;
}

export const showTag = (tag: string) => `${tag.slice(0, 4)} ${tag.slice(4)}`;

/** A mobile number as typed or pasted, kept as 03001234567: "+92 300 1234567" loses its country code. */
export function cleanPhone(typed: string): string {
  const digits = typed.replace(/\D/g, "").replace(/^00/, "");
  return (digits.startsWith("92") ? `0${digits.slice(2)}` : digits).slice(0, 11);
}

export const dateTime = (iso: string) =>
  new Date(iso).toLocaleString("en-GB", { timeZone: "Asia/Karachi", day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" });

export class WalletError extends Error {
  readonly status: number;
  constructor(status: number, message: string) { super(message); this.status = status; }
}

const FRIENDLY: Record<number, string> = {
  402: "You don't have enough balance for this.",
  423: "This wallet is frozen, so no money can move.",
  429: "Too many tries. Wait a while, then try again.",
  500: "Something went wrong on our side. Try again.",
};

/** GET without a body, POST with one. status 0 means we never heard back, so the result is unknown. */
export async function call<T>(path: string, body?: WalletAction): Promise<T> {
  let res: Response, data: T & { error?: { message: string } };
  try {
    res = await fetch(path, { method: body ? "POST" : "GET", cache: "no-store", headers: { "Content-Type": "application/json" }, body: body && JSON.stringify(body) });
    data = await res.json();
  } catch {
    throw new WalletError(0, "No connection. Check your internet and try again.");
  }
  if (!res.ok) throw new WalletError(res.status, FRIENDLY[res.status] ?? data.error?.message ?? "Could not finish this. Try again.");
  return data;
}
