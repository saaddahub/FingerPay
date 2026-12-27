"use client";

import { useEffect, useRef, useState } from "react";
import { AnimatePresence, motion, useReducedMotion } from "motion/react";
import { SegmentedControl, SegmentedControlItem } from "@astryxdesign/core/SegmentedControl";
import { TextInput } from "@astryxdesign/core/TextInput";
import type { DemoWallet, WalletAction } from "@/lib/fp/signup";
import { Coin } from "@/site/coin";
import { Glyph } from "../mobile/parts";
import w from "../mobile/wallet.module.css";
import { call, cleanPhone, fmt, paisa, press, showTag, spring, WalletError } from "./wallet-money";
import s from "./wallet-home.module.css";
import p from "./wallet-split.module.css";

type Party = { name: string; tag: string };
export type Flow =
  | { kind: "send" | "request"; to?: Party }
  | { kind: "pay"; request: DemoWallet["requests"][number] }
  | { kind: "bill"; biller: DemoWallet["billers"][number] };
type By = "id" | "phone" | "email";
type Step = "who" | "amount" | "review" | "done";

const ORDER: Step[] = ["who", "amount", "review", "done"];
const KEYS = ["1", "2", "3", "4", "5", "6", "7", "8", "9", ".", "0", "back"];
const cleanTag = (v: string) => v.toUpperCase().replace(/[^2-9A-HJ-NP-Z]/g, "").slice(0, 8);
const CONTACT = { phone: "Mobile number", email: "Email" } as const;

/** Fills while held for 1.2 s; letting go early cancels. A screen reader's activate (no pointer, no key) counts as confirmed. */
function HoldButton({ label, disabled, onConfirm }: { label: string; disabled: boolean; onConfirm: () => void }) {
  const [holding, setHolding] = useState(false);
  const timer = useRef(0);
  const stop = () => { window.clearTimeout(timer.current); setHolding(false); };
  const start = () => {
    if (disabled || holding) return;
    setHolding(true);
    timer.current = window.setTimeout(() => { setHolding(false); navigator.vibrate?.(12); onConfirm(); }, 1200);
  };
  useEffect(() => () => window.clearTimeout(timer.current), []);
  const isKey = (key: string) => key === "Enter" || key === " ";
  return (
    <button type="button" className={`${w.chargeButton} ${s.hold}`} data-holding={holding} aria-disabled={disabled} aria-describedby="hold-hint"
      onPointerDown={(e) => { if (e.button === 0) start(); }} onPointerUp={stop} onPointerLeave={stop} onPointerCancel={stop} onBlur={stop}
      onContextMenu={(e) => e.preventDefault()}
      onKeyDown={(e) => { if (isKey(e.key)) { e.preventDefault(); if (!e.repeat) start(); } }}
      onKeyUp={(e) => { if (isKey(e.key)) { e.preventDefault(); stop(); } }}
      onClick={(e) => { if (e.detail === 0 && !disabled) onConfirm(); }}>
      <span className={s.holdFill} aria-hidden="true" />
      <span className={s.holdLabel}>{label}</span>
    </button>
  );
}

export function WalletFlow({ flow, wallet, onWallet, onClose }: { flow: Flow; wallet: DemoWallet; onWallet: (w: DemoWallet) => void; onClose: () => void }) {
  const preset = flow.kind === "pay" ? flow.request.party : flow.kind === "bill" ? undefined : flow.to;
  const first: Step = flow.kind === "pay" ? "review" : preset ? "amount" : "who";
  const [step, setStep] = useState<Step>(first);
  const [direction, setDirection] = useState(1);
  const [typed, setTyped] = useState(preset?.tag ?? "");  // a FingerPay ID, mobile number or email, or the bill reference
  const [by, setBy] = useState<By>("id");
  const [emailAsked, setEmailAsked] = useState("");
  const [party, setParty] = useState<Party | null>(preset ?? null);
  const [looking, setLooking] = useState(false);
  const [amount, setAmount] = useState(flow.kind === "pay" ? flow.request.amount : "");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [receipt, setReceipt] = useState("");
  // One key per payment the user reviews: a retry reuses it, so the ledger can never take the money twice.
  const key = useRef("");
  const heading = useRef<HTMLHeadingElement>(null);
  const reduced = useReducedMotion();

  const biller = flow.kind === "bill" ? flow.biller : null;
  const spends = flow.kind !== "request";
  const mobile = biller?.category === "mobile";
  const value = paisa(amount), balance = paisa(wallet.balance);
  const short = spends && value > balance;
  const target = biller?.name ?? party?.name ?? "";
  const refOk = !!biller && typed.length === biller.referenceDigits && (!mobile || typed.startsWith("03"));
  const whoReady = biller ? refOk : !!party;
  const title = { who: biller ? (mobile ? `Top up ${biller.name}.` : `Pay ${biller.name}.`) : flow.kind === "request" ? "Who are you asking?" : "Who are you paying?",
    amount: "How much?", review: "Check the details.", done: flow.kind === "request" ? "Request sent" : biller ? "Bill paid" : "Payment sent" }[step];
  const people = [...new Map(wallet.activity.flatMap((m) => (m.party ? [[m.party.tag, m.party] as const] : []))).values()].slice(0, 5);

  function go(next: Step) {
    setDirection(ORDER.indexOf(next) > ORDER.indexOf(step) ? 1 : -1);
    setError("");
    if (next === "review") key.current = crypto.randomUUID();
    setStep(next);
  }
  const back = () => (step === first || step === "done" ? onClose() : go(ORDER[ORDER.indexOf(step) - 1]));

  useEffect(() => { heading.current?.focus({ preventScroll: true }); }, [step]);

  // Look the person up as soon as an ID or number is complete, so the name is confirmed before any amount is typed.
  // Nobody can tell when an email is complete, so that one waits for the button.
  const asked = biller || party ? "" : by === "email" ? emailAsked : typed.length === (by === "id" ? 8 : 11) && (by === "id" || typed.startsWith("03")) ? typed : "";
  useEffect(() => {
    if (!asked) return;
    let live = true;
    void (async () => {
      setLooking(true);
      try {
        const found = await call<{ party: Party }>("/api/v1/wallet", { action: "find", to: asked });
        if (live) setParty(found.party);
      } catch (e) {
        if (live) { setError(e instanceof Error ? e.message : "Could not find this person."); setEmailAsked(""); }
      } finally { if (live) setLooking(false); }
    })();
    return () => { live = false; setLooking(false); };
  }, [asked]);

  function type(value: string) { setTyped(value); setParty(null); setEmailAsked(""); setError(""); }
  const emailReady = by === "email" && !party && /^\S+@\S+\.\S{2,}$/.test(typed.trim());
  function next() {
    if (whoReady) go("amount");
    else if (!biller && emailReady && !looking) { setError(""); setEmailAsked(typed.trim()); }
  }

  useEffect(() => {
    const onKey = (e: globalThis.KeyboardEvent) => {
      if (e.key === "Escape" && !busy) { onClose(); return; }
      if (step !== "amount" || e.ctrlKey || e.metaKey || e.altKey) return;
      if (/^[\d.]$/.test(e.key)) setAmount((a) => press(a, e.key));
      else if (e.key === "Backspace") setAmount((a) => press(a, "back"));
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [step, busy, onClose]);

  async function submit() {
    if (busy) return;
    setBusy(true); setError("");
    const exact = fmt(value).replaceAll(",", "");
    const body: WalletAction = flow.kind === "pay" ? { action: "pay", request: flow.request.id }
      : flow.kind === "bill" ? { action: "bill", key: key.current, biller: flow.biller.code, reference: typed, amount: exact }
      : { action: flow.kind, key: key.current, to: party!.tag, amount: exact };
    try {
      const result = await call<{ id: string; wallet: DemoWallet }>("/api/v1/wallet", body);
      setReceipt(flow.kind === "pay" ? result.wallet.activity[0].id : result.id);
      onWallet(result.wallet);
      go("done");
    } catch (e) {
      // No answer or a server fault leaves the outcome unknown; retrying with the same key is safe.
      const unknown = e instanceof WalletError && (e.status === 0 || e.status >= 500);
      setError(unknown && spends ? "We couldn't confirm the payment. Try again: you won't be charged twice." : e instanceof Error ? e.message : "Could not finish this. Try again.");
    } finally { setBusy(false); }
  }

  const steps = ORDER.slice(ORDER.indexOf(first), 3);
  const slide = reduced ? 0 : 36;

  const top = <h2 id="flow-title" ref={heading} tabIndex={-1} className={step === "done" ? s.hiddenTitle : s.flowTitle}>{title}</h2>;

  return (
    <motion.section className={`${w.flow} ${s.flow} ${p.flow}`} role="dialog" aria-modal="true" aria-labelledby="flow-title"
      initial={{ opacity: 0, y: 24 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: 24 }} transition={spring}>
      {step !== "done" && (
        <header className={`${s.flowBar} ${p.flowBar}`}>
          <button type="button" className={w.bell} onClick={back} disabled={busy} aria-label={step === first ? "Close" : "Back"}><Glyph name={step === first ? "cross" : "back"} /></button>
          <span className={s.progress} role="img" aria-label={`Step ${steps.indexOf(step) + 1} of ${steps.length}`}>
            {steps.map((x) => <i key={x} data-on={ORDER.indexOf(x) <= ORDER.indexOf(step)} />)}
          </span>
        </header>
      )}

      <AnimatePresence mode="popLayout" initial={false} custom={direction}>
        <motion.section key={step} className={`${s.step} ${p.step}`} custom={direction} transition={spring}
          variants={{ enter: (d: number) => ({ opacity: 0, x: d * slide }), exit: (d: number) => ({ opacity: 0, x: d * -slide }) }}
          initial="enter" animate={{ opacity: 1, x: 0 }} exit="exit">

          {step === "who" && (
            <><section className={p.flowUpper} data-step={step}>{top}
              {biller ? (
                <TextInput label={biller.referenceLabel} value={typed} size="lg" inputMode="numeric" autoComplete="off" enterKeyHint="next" width="100%"
                  placeholder={mobile ? "03001234567" : undefined}
                  description={`${typed.length} of ${biller.referenceDigits} digits${mobile ? ", starting with 03" : ""}`}
                  status={refOk ? { type: "success" } : mobile && typed.length > 1 && !typed.startsWith("03") ? { type: "error", message: "Mobile numbers start with 03." } : undefined}
                  onChange={(v) => setTyped(v.replace(/\D/g, "").slice(0, biller.referenceDigits))} onEnter={next} />
              ) : (
                <>
                <SegmentedControl label="Find them by" layout="fill" size="lg" value={by} onChange={(v) => { setBy(v as By); type(""); }}>
                  <SegmentedControlItem value="id" label="ID" />
                  <SegmentedControlItem value="phone" label="Phone" />
                  <SegmentedControlItem value="email" label="Email" />
                </SegmentedControl>
                {by === "id" ? (
                <TextInput label="FingerPay ID" value={typed.length > 4 ? showTag(typed) : typed} size="lg" autoComplete="off" autoCapitalize="characters" hasAutoCorrect={false} hasSpellCheck={false} enterKeyHint="next" width="100%"
                  placeholder="K7QM 2XPD" isLoading={looking} description={`${typed.length} of 8 characters. It's on the other person's wallet card.`}
                  status={error ? { type: "error", message: error } : party ? { type: "success" } : undefined}
                  onChange={(v) => type(cleanTag(v))} onEnter={next} />
                ) : (
                <TextInput key={by} label={CONTACT[by]} value={typed} size="lg" type={by === "phone" ? "tel" : "email"} autoComplete="off" hasAutoCorrect={false} hasSpellCheck={false} enterKeyHint={by === "email" ? "search" : "next"} width="100%"
                  placeholder={by === "phone" ? "03001234567" : "name@example.com"} isLoading={looking}
                  description={by === "phone" ? "The mobile number they signed up with." : "The email they signed up with."}
                  status={error ? { type: "error", message: error } : by === "phone" && typed.length > 1 && !typed.startsWith("03") ? { type: "error", message: "Mobile numbers start with 03." } : party ? { type: "success" } : undefined}
                  onChange={(v) => type(by === "phone" ? cleanPhone(v) : v.slice(0, 254))} onEnter={next} />
                )}
                </>
              )}
              <section aria-live="polite" className={s.found}>
                {party && (
                  <motion.p className={s.person} initial={{ opacity: 0, y: 6 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.2 }}>
                    <span className={w.rowIcon} data-credit="true"><Glyph name="check" /></span>
                    <span className={w.rowCopy}><strong className={s.clip}>{party.name}</strong><small>{showTag(party.tag)}</small></span>
                  </motion.p>
                )}
                {party && by === "phone" && <p className={s.hint}>Phone numbers aren&apos;t verified yet. Make sure this is the right person.</p>}
              </section>
              </section><section className={`${p.lower} ${p.flowLower}`}>
              {!biller && !party && people.length > 0 && (
                <section aria-label="Recent people">
                  <p className={s.hint}>Recent</p>
                  <ul className={w.rows}>
                    {people.map((p) => (
                      <li key={p.tag}>
                        <button type="button" className={w.row} onClick={() => { type(p.tag); setBy("id"); setParty(p); }}>
                          <span className={w.rowIcon}><Glyph name="user" /></span>
                          <span className={w.rowCopy}><strong className={s.clip}>{p.name}</strong><small>{showTag(p.tag)}</small></span>
                        </button>
                      </li>
                    ))}
                  </ul>
                </section>
              )}
              <button type="button" className={`${w.chargeButton} ${s.bottom}`} aria-disabled={!whoReady && !(emailReady && !looking)} onClick={next}>{by === "email" && !party ? (looking ? "Looking…" : "Find person") : "Continue"}</button>
            </section></>
          )}

          {step === "amount" && (
            <><section className={p.flowUpper} data-step={step}>{top}
              <p className={s.hint}>{flow.kind === "request" ? "Asking" : "To"} {target}</p>
              <p className={`${w.entry} ${s.entry} ${p.money}`} aria-live="polite" data-short={short}><span className={w.currency}>PKR</span><span data-empty={!amount}>{amount ? amount.replace(/^\d+/, (x) => fmt(BigInt(x) * 100n).slice(0, -3)) : "0"}</span></p>
              <p className={short ? s.error : s.hint} role={short ? "alert" : undefined}>{spends ? <>You have <b className={p.money}>PKR {fmt(wallet.balance)}</b></> : "They choose whether to pay."}{short && ". Enter a smaller amount."}</p>
              </section><section className={`${p.lower} ${p.flowLower}`}>
              <section className={`${w.keypad} ${s.bottom}`} aria-label="Keypad">
                {KEYS.map((k) => <button key={k} type="button" aria-label={k === "back" ? "Delete last digit" : k === "." ? "Decimal point" : undefined} onClick={() => setAmount((a) => press(a, k))}>{k === "back" ? <Glyph name="back" /> : k}</button>)}
              </section>
              <button type="button" className={w.chargeButton} aria-disabled={value <= 0n || short} onClick={() => { if (value > 0n && !short) go("review"); }}>
                {value > 0n ? "Continue" : "Enter an amount"}
              </button>
            </section></>
          )}

          {step === "review" && (
            <><section className={p.flowUpper} data-step={step}>{top}
              <p className={`${w.flowAmount} ${p.money}`}><span className={w.currency}>PKR </span>{fmt(value)}</p>
              </section><section className={`${p.lower} ${p.flowLower}`}>
              <dl className={w.receipt}>
                <dt>{flow.kind === "request" ? "From" : "To"}</dt><dd>{target}</dd>
                {biller ? <><dt>{biller.referenceLabel}</dt><dd>{typed}</dd><dt>Biller</dt><dd>Simulated</dd></> : <>{by !== "id" && <><dt>{CONTACT[by]}</dt><dd className={s.anywhere}>{typed.trim()}</dd></>}<dt>FingerPay ID</dt><dd>{showTag(party!.tag)}</dd></>}
                {spends && <><dt>Fee</dt><dd className={p.money}>PKR 0.00</dd><dt>Balance after</dt><dd className={p.money}>{short ? "Not enough balance" : `PKR ${fmt(balance - value)}`}</dd></>}
              </dl>
              {(error || short) && <p className={s.error} role="alert">{error || `You have PKR ${fmt(wallet.balance)}, which is not enough.`}</p>}
              <section className={s.confirm}>
                {spends ? (
                  <>
                    <HoldButton label={busy ? "Please wait…" : short ? "Not enough balance" : `Hold to pay PKR ${fmt(value)}`} disabled={busy || short} onConfirm={submit} />
                    <p id="hold-hint" className={s.hint}>Payments can&apos;t be undone. Check the {biller ? "number" : "name"} first.</p>
                  </>
                ) : <button type="button" className={w.chargeButton} aria-disabled={busy} onClick={submit}>{busy ? "Please wait…" : `Request PKR ${fmt(value)}`}</button>}
              </section>
            </section></>
          )}

          {step === "done" && (
            <><section className={p.flowUpper} data-step={step}>{top}
              <section className={`${w.verdict} ${s.verdict}`} data-kind="settled">
                <span className={w.sheen} />
                <p className={w.verdictHead}><Glyph name="check" />{title}</p>
                <p className={`${w.verdictAmount} ${p.money}`}><span className={w.currency}>PKR </span>{fmt(value)}</p>
                <p className={w.verdictDetail}>{flow.kind === "request" ? `${target} can now pay or decline.` : biller ? `${target}, paid with demo money.` : `${target} has it now.`}</p>
                <Coin id="coin-done" className={s.seal} />
                {!reduced && <span className={s.burst} aria-hidden="true">{Array.from({ length: 10 }, (_, i) => (
                  <motion.i key={i} initial={{ x: 0, y: 0, opacity: 1, scale: 1 }} animate={{ x: Math.cos(i * 0.628) * 46, y: Math.sin(i * 0.628) * 46, opacity: 0, scale: 0.3 }} transition={{ duration: 0.36, ease: "easeOut" }} />
                ))}</span>}
              </section>
              </section><section className={`${p.lower} ${p.flowLower}`}>
              <dl className={w.receipt}>
                {spends && <><dt>Fee</dt><dd className={p.money}>PKR 0.00</dd><dt>Balance</dt><dd className={p.money}>PKR {fmt(wallet.balance)}</dd></>}
                {biller && <><dt>{biller.referenceLabel}</dt><dd>••{typed.slice(-4)}</dd><dt>Biller</dt><dd>Simulated, no real bill paid</dd></>}
                <dt>{spends ? "Payment no." : "Request no."}</dt><dd>{receipt.slice(0, 8).toUpperCase()}</dd>
              </dl>
              <button type="button" className={`${w.chargeButton} ${s.bottom}`} onClick={onClose}>Done</button>
            </section></>
          )}
        </motion.section>
      </AnimatePresence>
    </motion.section>
  );
}
