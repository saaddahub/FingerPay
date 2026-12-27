import type { NextRequest } from "next/server";
import { encryptPii } from "@/lib/fp/crypto";
import { db } from "@/lib/fp/db";
import { env } from "@/lib/fp/env";
import { HttpError } from "@/lib/fp/errors";
import { handle, ok } from "@/lib/fp/route";
import { signupProfileSchema } from "@/lib/fp/signup";
import { accountUser, readWallet, sameOrigin } from "@/lib/fp/wallet";

export const dynamic = "force-dynamic";

export function GET(request: NextRequest) {
  return handle("account.read", async () => {
    const user = await accountUser(request);
    return ok({ email: user.email, wallet: await readWallet(user.id) });
  });
}

export function POST(request: NextRequest) {
  return handle("account.create", async () => {
    const user = await accountUser(request);
    sameOrigin(request);
    const body = await request.text();
    if (body.length > 8192) throw new HttpError(413, "BODY_TOO_LARGE", "Account details are too long.");
    let raw: unknown;
    try { raw = JSON.parse(body); } catch { throw new HttpError(400, "INVALID_BODY", "Enter valid account details."); }
    const parsed = signupProfileSchema.safeParse(raw);
    if (!parsed.success) throw new HttpError(400, "INVALID_BODY", `Check ${parsed.error.issues[0].path.join(" ")}: ${parsed.error.issues[0].message}`);
    const encrypted = encryptPii(env().keyring, JSON.stringify(parsed.data), { table: "signup_profiles", column: "details_enc", rowId: user.id });
    await db()`select fp.api_complete_signup(${user.id}::uuid, ${parsed.data.accountType}, ${encrypted})`;
    return ok({ email: user.email, wallet: await readWallet(user.id) });
  });
}
