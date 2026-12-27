import { test } from "node:test";
import assert from "node:assert/strict";
import { signupProfileSchema, credentialsSchema, partyName, walletActionSchema, walletTag, type SignupProfile } from "./signup.ts";

const customer = { accountType: "customer", fullName: "Ayesha Khan", phone: "03001234567", dateOfBirth: "2000-02-29", address: "12 Test Street", city: "Lahore", postalCode: "54000", occupation: "Student", consent: true };
const merchant = { ...customer, accountType: "merchant", businessName: "Test Store", businessType: "Grocery", businessAddress: "25 Test Road", businessCity: "Lahore", registrationNumber: "" };

test("customer and merchant profiles require their own complete details", () => {
  assert.equal(signupProfileSchema.safeParse(customer).success, true);
  assert.equal(signupProfileSchema.safeParse(merchant).success, true);
  for (const change of [{ consent: false }, { dateOfBirth: "2001-02-29" }, { dateOfBirth: "2999-01-01" }, { phone: "123" }, { postalCode: "12" }, { fullName: " " }, { accountType: "BANK_ADMIN" }, { bonus: 99999 }]) {
    assert.equal(signupProfileSchema.safeParse({ ...customer, ...change }).success, false);
  }
  assert.equal(signupProfileSchema.safeParse({ ...customer, accountType: "merchant" }).success, false);
  assert.equal(signupProfileSchema.safeParse({ ...merchant, accountType: "customer" }).success, false);
});

test("signup requires a strong-length password while existing logins keep working", () => {
  assert.equal(credentialsSchema.safeParse({ action: "signup", email: "a@example.com", password: "short" }).success, false);
  assert.equal(credentialsSchema.safeParse({ action: "signup", email: "a@example.com", password: "a-long-password" }).success, false);
  assert.equal(credentialsSchema.safeParse({ action: "signup", email: "a@example.com", password: "A-long-password1!" }).success, true);
  assert.equal(credentialsSchema.safeParse({ action: "login", email: "a@example.com", password: "oldpass" }).success, true);
});

test("other people see a first name and initial, or the shop name", () => {
  assert.equal(partyName(customer as SignupProfile), "Ayesha K.");
  assert.equal(partyName({ ...customer, fullName: "Ayesha" } as SignupProfile), "Ayesha");
  assert.equal(partyName(merchant as SignupProfile), "Test Store");
});

test("wallet actions accept only exact amounts, known actions and a clean FingerPay ID", () => {
  assert.equal(walletTag.parse("k7qm 2xpd"), "K7QM2XPD");
  for (const bad of ["", "K7QM2XP", "K7QM2XPDD", "K7QM2XP0", "K7QM2XPI"]) assert.equal(walletTag.safeParse(bad).success, false, bad);
  const found = (to: string) => { const r = walletActionSchema.safeParse({ action: "find", to }); return r.success && r.data.action === "find" ? r.data.to : null; };
  assert.equal(found("k7qm 2xpd"), "K7QM2XPD");
  for (const same of ["03001234567", "0300-123 4567", "+92 300 1234567", "00923001234567"]) assert.equal(found(same), "03001234567", same);
  assert.equal(found(" Ayesha@Example.com "), "ayesha@example.com");
  for (const bad of ["0300123456", "02001234567", "ayesha@", "", "x".repeat(250) + "@a.com"]) assert.equal(found(bad), null, bad);
  assert.equal(walletActionSchema.safeParse({ action: "send", key: crypto.randomUUID(), to: "03001234567", amount: "1" }).success, false, "money is sent to an ID only");
  const send = { action: "send", key: crypto.randomUUID(), to: "K7QM2XPD", amount: "10.50" };
  assert.equal(walletActionSchema.safeParse(send).success, true);
  for (const change of [{ amount: "-1" }, { amount: "1.005" }, { amount: "1e3" }, { amount: 10 }, { key: "x" }, { from: "someone" }, { action: "mint" }]) {
    assert.equal(walletActionSchema.safeParse({ ...send, ...change }).success, false, JSON.stringify(change));
  }
});
