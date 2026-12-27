import { test } from "node:test";
import assert from "node:assert/strict";
import { cleanPhone, fmt, paisa, press } from "./wallet-money.ts";

test("amounts stay exact between strings and paisa", () => {
  for (const [text, p] of [["", 0n], ["12.", 1200n], ["0.5", 50n], ["1234.56", 123456n], ["-50.25", -5025n], ["-0.05", -5n]] as const) assert.equal(paisa(text), p, text);
  assert.equal(fmt("1234567.5"), "1,234,567.50");
  assert.equal(fmt("-50.25"), "50.25");
  assert.equal(fmt(5n), "0.05");
});

test("a mobile number is kept in one form however it is typed", () => {
  for (const v of ["03001234567", "+92 300 1234567", "0092-300-1234567", "0300 123 4567 89"]) assert.equal(cleanPhone(v), "03001234567", v);
  assert.equal([..."923001234567"].reduce((v, k) => cleanPhone(v + k), ""), "03001234567");
  assert.equal(cleanPhone("abc"), "");
});

test("the keypad can only build a valid amount", () => {
  const type = (keys: string) => [...keys].reduce(press, "");
  assert.equal(type("0050"), "50");
  assert.equal(type(".5"), "0.5");
  assert.equal(type("12.345"), "12.34");
  assert.equal(type("1.2.3"), "1.23");
  assert.equal(type("12345678"), "123456");
  assert.equal(press("12.3", "back"), "12.");
});
