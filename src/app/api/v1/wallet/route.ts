import type { NextRequest } from "next/server";
import { db } from "@/lib/fp/db";
import { HttpError } from "@/lib/fp/errors";
import { handle, ok, parseBody, rateLimit } from "@/lib/fp/route";
import { walletActionSchema, walletTag } from "@/lib/fp/signup";
import { accountUser, lookup, readWallet, sameOrigin } from "@/lib/fp/wallet";

export const dynamic = "force-dynamic";

/** Who is behind a FingerPay ID, so the sender sees a name before paying. */
export function GET(request: NextRequest) {
  return handle("wallet.lookup", async () => {
    const user = await accountUser(request);
    await rateLimit(`wallet-lookup:${user.id}`, 60, 15);
    const tag = walletTag.safeParse(request.nextUrl.searchParams.get("id"));
    if (!tag.success) throw new HttpError(400, "INVALID_ID", "A FingerPay ID has 8 letters and numbers.");
    return ok({ party: await lookup(user.id, tag.data) });
  });
}

export function POST(request: NextRequest) {
  return handle("wallet.action", async () => {
    sameOrigin(request);
    const user = await accountUser(request);
    await rateLimit(`wallet-move:${user.id}`, 60, 15);
    const body = await request.text();
    if (body.length > 1024) throw new HttpError(413, "BODY_TOO_LARGE", "Request is too long.");
    const input = parseBody(body, walletActionSchema);
    const sql = db();
    // The database takes the payer from the session user, never from the request body.
    let id: string | undefined;
    switch (input.action) {
      case "send":
        [{ id }] = await sql`select fp.api_wallet_send(${user.id}::uuid, ${input.key}::uuid, ${input.to}, ${input.amount}::numeric) as id`;
        break;
      case "request":
        [{ id }] = await sql`select fp.api_wallet_request(${user.id}::uuid, ${input.key}::uuid, ${input.to}, ${input.amount}::numeric) as id`;
        break;
      case "bill":
        [{ id }] = await sql`select fp.api_wallet_pay_bill(${user.id}::uuid, ${input.key}::uuid, ${input.biller}, ${input.reference}, ${input.amount}::numeric) as id`;
        break;
      default:
        await sql`select fp.api_wallet_answer_request(${user.id}::uuid, ${input.request}::uuid, ${input.action})`;
        id = input.request;
    }
    return ok({ id, wallet: await readWallet(user.id) });
  });
}
