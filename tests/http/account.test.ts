// Runs against the isolated local Supabase stack in CI; never creates accounts on a hosted project.
import { test } from "node:test";
import assert from "node:assert/strict";
import { randomInt, randomUUID } from "node:crypto";
import { createClient } from "@supabase/supabase-js";

process.loadEnvFile(".env.local");
const BASE = process.env.FP_TEST_BASE_URL ?? "http://127.0.0.1:3000";
const local = ["127.0.0.1", "localhost"].includes(new URL(process.env.NEXT_PUBLIC_SUPABASE_URL!).hostname);
const personal = { fullName: "Signup Test", dateOfBirth: "2000-01-31", occupation: "Student", address: "12 Test Street", city: "Lahore", postalCode: "54000", consent: true };

test("customer and merchant signup persist exactly one bonus across web and bearer sessions", { skip: !local }, async () => {
  let customerCookie = "";
  const sessions: string[] = [];
  // Fresh numbers each run: a number shared with an earlier run's wallet is refused on purpose.
  const phones = [0, 1].map(() => `03${String(randomInt(1e9)).padStart(9, "0")}`), emails: string[] = [], passwords: string[] = [];
  for (const accountType of ["customer", "merchant"]) {
    const email = `signup-${randomUUID()}@fingerpay.test`;
    const password = `Test-${randomUUID()}A1`;
    passwords.push(password);
    const phone = phones[emails.push(email) - 1];
    const signup = await fetch(`${BASE}/api/v1/session`, {
      method: "POST", headers: { "content-type": "application/json", origin: BASE },
      body: JSON.stringify({ action: "signup", email, password }),
    });
    assert.equal(signup.status, 200);
    assert.equal((await signup.json()).signedIn, true);
    const cookie = signup.headers.getSetCookie().map((c) => c.split(";")[0]).join("; ");
    sessions.push(cookie);
    assert.ok(cookie);
    const headers = { cookie, origin: BASE, "content-type": "application/json" };
    const incomplete = await fetch(`${BASE}/api/v1/account`, { headers });
    assert.equal((await incomplete.json()).wallet, null);
    const profile = { ...personal, phone, accountType, ...(accountType === "merchant" ? { businessName: "Test Store", businessType: "Grocery", businessAddress: "25 Test Road", businessCity: "Lahore", registrationNumber: "" } : {}) };
    const create = () => fetch(`${BASE}/api/v1/account`, { method: "POST", headers, body: JSON.stringify(profile) });
    const results = await Promise.all([create(), create()]);
    for (const result of results) {
      assert.equal(result.status, 200);
      const { wallet } = await result.json();
      assert.equal(wallet.balance, "200.00");
      assert.equal(wallet.activity.length, 1);
      assert.equal(wallet.demo, true);
      assert.deepEqual(wallet.profile, profile);
    }
    const invalid = await fetch(`${BASE}/api/v1/account`, { method: "POST", headers, body: JSON.stringify({ ...profile, bonus: 10000 }) });
    assert.equal(invalid.status, 400);
    const foreign = await fetch(`${BASE}/api/v1/account`, { method: "POST", headers: { ...headers, origin: "https://other.example" }, body: JSON.stringify(profile) });
    assert.equal(foreign.status, 403);
    // Native apps use the same account through a verified bearer token.
    const auth = createClient(process.env.NEXT_PUBLIC_SUPABASE_URL!, process.env.NEXT_PUBLIC_SUPABASE_ANON_KEY!, { auth: { persistSession: false, autoRefreshToken: false } });
    const { data, error } = await auth.auth.signInWithPassword({ email, password });
    assert.equal(error, null);
    const native = await fetch(`${BASE}/api/v1/account`, { headers: { authorization: `Bearer ${data.session!.access_token}` } });
    assert.equal((await native.json()).wallet.balance, "200.00");
    const staff = await fetch(`${BASE}/api/v1/me`, { headers });
    assert.equal(staff.status, 401, "signup does not grant merchant terminal permissions");
    if (accountType === "customer") customerCookie = cookie;
    else {
      const other = await fetch(`${BASE}/api/v1/account`, { headers: { cookie: customerCookie } });
      assert.equal((await other.json()).wallet.profile.accountType, "customer");
    }
  }
  // Money between the two wallets, through the public API only.
  const [customer, merchant] = sessions.map((cookie) => {
    const headers = { cookie, origin: BASE, "content-type": "application/json" };
    return {
      wallet: async () => (await (await fetch(`${BASE}/api/v1/account`, { headers })).json()).wallet,
      find: (to: string) => fetch(`${BASE}/api/v1/wallet`, { method: "POST", headers, body: JSON.stringify({ action: "find", to }) }),
      act: (body: object, origin = BASE) => fetch(`${BASE}/api/v1/wallet`, { method: "POST", headers: { ...headers, origin }, body: JSON.stringify(body) }),
    };
  });
  const shop = (await merchant.wallet()).tag, person = (await customer.wallet()).tag;
  assert.deepEqual((await (await customer.find(shop)).json()).party, { name: "Test Store", tag: shop });
  for (const contact of [`+92${phones[1].slice(1)}`, emails[1].toUpperCase()]) {
    assert.deepEqual((await (await customer.find(contact)).json()).party, { name: "Test Store", tag: shop }, contact);
  }
  for (const nobody of ["ZZZZZZZZ", "nobody@fingerpay.test", phones[0], emails[0], "0300"]) assert.equal((await customer.find(nobody)).status, 400, nobody);
  const send = { action: "send", key: randomUUID(), to: shop, amount: "50.25" };
  const twice = await Promise.all([customer.act(send), customer.act(send)]);
  assert.deepEqual(twice.map((r) => r.status), [200, 200], "a double tap is accepted");
  assert.equal((await customer.wallet()).balance, "149.75", "and paid once");
  assert.equal((await customer.act({ ...send, key: randomUUID(), amount: "500" })).status, 402);
  assert.equal((await customer.act({ ...send, key: randomUUID() }, "https://other.example")).status, 403);
  assert.equal((await customer.act({ ...send, key: randomUUID(), from: person })).status, 400, "the payer cannot be supplied");
  assert.equal((await merchant.act({ action: "request", key: randomUUID(), to: person, amount: "20" })).status, 200);
  const [request] = (await customer.wallet()).requests;
  assert.equal(request.party.name, "Test Store");
  assert.equal((await merchant.act({ action: "pay", request: request.id })).status, 403, "only the payer can pay a request");
  assert.equal((await customer.act({ action: "pay", request: request.id })).status, 200);
  const bill = await customer.act({ action: "bill", key: randomUUID(), biller: "lesco", reference: "12345678901234", amount: "29.75" });
  const after = (await bill.json()).wallet;
  assert.equal(after.balance, "100.00");
  assert.deepEqual(after.activity.map((m: { label: string; amount: string }) => `${m.label} ${m.amount}`), ["LESCO -29.75", "Test Store -20.00", "Test Store -50.25", "Signup bonus 200.00"]);
  assert.equal(JSON.stringify(after).includes("12345678901234"), false, "the full bill reference is not returned");
  assert.equal((await merchant.wallet()).balance, "270.25");

  // Changing the password needs the current one, and ends every other session at once.
  const jar = (r: Response) => r.headers.getSetCookie().filter((c) => !/=;|Max-Age=0/i.test(c)).map((c) => c.split(";")[0]).join("; ");
  const session = (method: string, body: object | undefined, cookie = "", path = "", origin = BASE) =>
    fetch(`${BASE}/api/v1/session${path}`, { method, headers: { cookie, origin, "content-type": "application/json" }, body: body && JSON.stringify(body) });
  const signedIn = async (cookie: string) => (await fetch(`${BASE}/api/v1/account`, { headers: { cookie } })).status;
  const login = (password: string) => session("POST", { action: "login", email: emails[1], password });
  const next = `Next-${randomUUID()}A1`;
  assert.equal((await session("PATCH", { password: passwords[1], next })).status, 401, "signed out");
  assert.equal((await session("PATCH", { password: passwords[1], next }, sessions[1], "", "https://other.example")).status, 403);
  assert.equal((await session("PATCH", { password: "Wrong-password-1", next }, sessions[1])).status, 400, "wrong current password");
  assert.equal((await session("PATCH", { password: passwords[1], next: "short" }, sessions[1])).status, 400, "weak password");
  assert.equal((await session("PATCH", { password: passwords[1], next, email: emails[0] }, sessions[1])).status, 400, "the account cannot be chosen");
  const elsewhere = jar(await login(passwords[1]));
  assert.equal(await signedIn(elsewhere), 200);
  const changed = await session("PATCH", { password: passwords[1], next }, sessions[1]);
  assert.equal(changed.status, 200);
  sessions[1] = jar(changed);
  assert.equal(await signedIn(sessions[1]), 200, "still signed in here");
  assert.equal(await signedIn(elsewhere), 401, "signed out there");
  assert.equal((await login(passwords[1])).status, 400, "the old password stops working");
  const second = jar(await login(next));
  assert.equal(await signedIn(second), 200);
  assert.equal((await session("DELETE", undefined, "", "?scope=others")).status, 401);
  assert.equal((await session("DELETE", undefined, sessions[1], "?scope=others")).status, 200);
  assert.deepEqual([await signedIn(sessions[1]), await signedIn(second)], [200, 401]);

  for (const cookie of sessions) {
    const logout = await fetch(`${BASE}/api/v1/session`, { method: "DELETE", headers: { cookie, origin: BASE } });
    assert.equal(logout.status, 200);
  }
});

test("account endpoints reject anonymous access and session writes require the same origin", async () => {
  assert.equal((await fetch(`${BASE}/api/v1/wallet`, { method: "POST", body: "{}" })).status, 401);
  assert.equal((await fetch(`${BASE}/api/v1/account`)).status, 401);
  assert.equal((await fetch(`${BASE}/api/v1/account`, { method: "POST", body: "{}" })).status, 401);
  assert.equal((await fetch(`${BASE}/api/v1/session`, { method: "POST", headers: { origin: "https://other.example" }, body: "{}" })).status, 403);
});
