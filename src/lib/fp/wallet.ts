// The self-service demo wallet, shared by /api/v1/account and /api/v1/wallet. Simulated money only.
import type { NextRequest } from "next/server";
import { userFromRequest } from "./auth.ts";
import { decryptPii, phoneIndex } from "./crypto.ts";
import { db } from "./db.ts";
import { env } from "./env.ts";
import { HttpError } from "./errors.ts";
import { rateLimit } from "./route.ts";
import { partyName, signupProfileSchema, type DemoWallet, type SignupProfile } from "./signup.ts";

export async function accountUser(request: NextRequest) {
  if (!env().demoSignup) throw new HttpError(403, "DEMO_DISABLED", "Demo account signup is unavailable.");
  const user = await userFromRequest(request);
  if (!user) throw new HttpError(401, "FP401", "Please sign in to continue.");
  await rateLimit(`account:${user.id}`, 60, 30);
  return user;
}

/** Browsers always send Origin on a POST; the native apps send none and use a bearer token. */
export function sameOrigin(request: NextRequest) {
  const origin = request.headers.get("origin");
  const host = request.headers.get("host");
  if (origin && origin !== request.nextUrl.origin && origin !== (host ? `${request.nextUrl.protocol}//${host}` : null)) {
    throw new HttpError(403, "FP403", "Request origin is not allowed.");
  }
}

const profileOf = (details: Buffer, userId: string): SignupProfile =>
  signupProfileSchema.parse(JSON.parse(decryptPii(env().keyring, details, { table: "signup_profiles", column: "details_enc", rowId: userId })));

type PartyRow = { party_id: string; party_details: Buffer; party_tag: string };
const party = (row: PartyRow) =>
  ({ name: partyName(profileOf(row.party_details, row.party_id)), tag: row.party_tag });

/** Who is behind a FingerPay ID, mobile number or email (already normalized), so the sender sees a name before paying. */
export async function lookup(userId: string, to: string) {
  const sql = db();
  const isEmail = to.includes("@"), isPhone = to.startsWith("03");
  // Numbers and emails can be guessed, unlike IDs, so guessing them has to be slow.
  if (isEmail || isPhone) await rateLimit(`wallet-contact:${userId}`, 3600, 20);
  const [row] = isEmail || isPhone
    ? await sql`select * from fp.api_wallet_find(${userId}::uuid, ${isPhone ? phoneIndex(env().lookupKey, to) : null}::bytea, ${isEmail ? to : null})`
    : await sql`select * from fp.api_wallet_lookup(${userId}::uuid, ${to})`;
  return party(row as PartyRow);
}

export async function readWallet(userId: string): Promise<DemoWallet | null> {
  const sql = db();
  const [row] = await sql`select * from fp.api_signup_wallet(${userId}::uuid)`;
  if (!row) return null;
  const profile = profileOf(row.details_enc, userId);
  const [moves, requests, billers] = await Promise.all([
    sql`select * from fp.api_wallet_activity(${userId}::uuid)`,
    sql`select * from fp.api_wallet_requests(${userId}::uuid)`,
    sql`select * from fp.api_wallet_billers()`,
    sql`select fp.api_wallet_index_phone(${userId}::uuid, ${phoneIndex(env().lookupKey, profile.phone)}::bytea)`,
  ]);
  const seen = new Map<string, ReturnType<typeof party>>();
  const who = (r: PartyRow) => {
    if (!r.party_id) return null;
    if (!seen.has(r.party_id)) seen.set(r.party_id, party(r));
    return seen.get(r.party_id)!;
  };
  return {
    profile,
    balance: row.balance, currency: "PKR", demo: true,
    tag: row.tag, monthIn: row.month_in, monthOut: row.month_out,
    activity: moves.map((m) => {
      const other = who(m as PartyRow);
      return {
        id: m.journal_id,
        kind: m.kind === "BILL_PAYMENT" ? "bill" : m.kind === "DEMO_CREDIT" ? "credit" : "transfer",
        label: m.biller ?? other?.name ?? "Signup bonus",
        party: other,
        referenceLast4: m.reference_last4,
        amount: m.amount, balanceAfter: m.balance_after,
        createdAt: new Date(m.created_at).toISOString(),
      };
    }),
    requests: requests.map((r) => ({
      id: r.request_id, incoming: r.incoming, amount: r.amount,
      party: who(r as PartyRow)!, createdAt: new Date(r.created_at).toISOString(),
    })),
    billers: billers.map((b) => ({ code: b.code, name: b.name, category: b.category, referenceLabel: b.reference_label, referenceDigits: b.reference_digits })),
  };
}
