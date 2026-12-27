"use client";

import Link from "next/link";
import { useState, type FormEvent, type ReactNode } from "react";
import { BottomSheet } from "@astryxdesign/core/BottomSheet";
import { Collapsible } from "@astryxdesign/core/Collapsible";
import { VStack } from "@astryxdesign/core/Layout";
import { Switch } from "@astryxdesign/core/Switch";
import { Heading, Text } from "@astryxdesign/core/Text";
import { TextInput } from "@astryxdesign/core/TextInput";
import type { DemoWallet } from "@/lib/fp/signup";
import w from "../mobile/wallet.module.css";
import { changePassword, showTag, signOutOthers, statement, statementMonth } from "./wallet-money";
import s from "./wallet-home.module.css";
import p from "./wallet-split.module.css";

// Profile: only options the server really carries out. Thumb lock, limits and two-step sign-in wait for their database work.

type Party = NonNullable<DemoWallet["activity"][number]["party"]>;
export type Option = "details" | "people" | "statements" | "password" | "devices" | "help";

const icons = {
  details: "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8ZM4 21a8 8 0 0 1 16 0",
  people: "M9 11.5a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7ZM2.5 20a6.5 6.5 0 0 1 13 0M16 4.8a3.5 3.5 0 0 1 0 6.4M18.5 14.5A6.5 6.5 0 0 1 21.5 20",
  statements: "M12 4v11m0 0-4-4m4 4 4-4M5 19h14",
  password: "M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3",
  devices: "M8 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Zm3 15h2",
  safety: "M12 3l7 3v5c0 4.5-3 8-7 10-4-2-7-5.5-7-10V6l7-3Z",
  hide: "m3 3 18 18M10.6 10.7a2 2 0 0 0 2.7 2.7M9 6.4A11 11 0 0 1 12 6c6.4 0 10 6 10 6a13 13 0 0 1-2.2 2.6M6.2 7.6A15 15 0 0 0 2 12s3.6 6 10 6a10 10 0 0 0 4.4-1",
  help: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18ZM9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.7.3-1 .8-1 1.7M12 16.5h.01",
  contact: "M4 6h16v12H4zM4 7l8 6 8-6",
  go: "M15 6l-6 6 6 6M9 12h11",
} as const;
type IconName = keyof typeof icons;
const Svg = ({ name }: { name: IconName }) => (
  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.65" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={icons[name]} /></svg>
);
const Row = ({ icon, label, hint, end = <span className={s.go}><Svg name="go" /></span> }: { icon: IconName; label: string; hint: string; end?: ReactNode }) => (
  <><span className={w.rowIcon}><Svg name={icon} /></span><span className={w.rowCopy}><strong className={s.clip}>{label}</strong><small>{hint}</small></span>{end}</>
);

function peopleIn(activity: DemoWallet["activity"]): Party[] {
  return [...new Map(activity.flatMap((m) => (m.party ? [[m.party.tag, m.party] as const] : []))).values()];
}

export function ProfileOptions({ wallet, hidden, onHidden, onOpen }: {
  wallet: DemoWallet; hidden: boolean; onHidden: (hidden: boolean) => void; onOpen: (option: Option) => void;
}) {
  const people = peopleIn(wallet.activity).length;
  const open = (id: Option, label: string, hint: string) => (
    <li key={id}><button type="button" className={w.row} aria-haspopup="dialog" onClick={() => onOpen(id)}><Row icon={id} label={label} hint={hint} /></button></li>
  );
  const visit = (icon: IconName, href: string, label: string, hint: string) => (
    <li key={icon}><Link className={`${w.row} ${p.rowLink}`} href={href}><Row icon={icon} label={label} hint={hint} /></Link></li>
  );
  const groups: [string, ReactNode[]][] = [
    ["Account", [
      open("details", "Personal details", "Name, mobile, email and address"),
      open("people", "People you've paid or been paid by", people === 1 ? "1 person" : `${people} people`),
      open("statements", "Statements", "Download your activity"),
    ]],
    ["Security", [
      open("password", "Change password", "Signs you out on other devices"),
      open("devices", "Sign out other devices", "Lost a phone, or used a shared one?"),
      visit("safety", "/security", "How we protect you", "Your thumb, your money and your data"),
    ]],
    ["Preferences", [
      <li key="hide" className={w.row}><Row icon="hide" label="Hide amounts" hint="Remembered on this device" end={<Switch label="Hide amounts" isLabelHidden value={hidden} onChange={onHidden} />} /></li>,
    ]],
    ["Help", [
      open("help", "Help and questions", "Quick answers"),
      visit("contact", "/contact", "Contact us", "Ask a question or report a problem"),
    ]],
  ];
  return groups.map(([title, rows]) => (
    <section key={title} className={p.group} aria-label={title}>
      <Heading level={3} color="inherit">{title}</Heading>
      <ul className={w.rows}>{rows}</ul>
    </section>
  ));
}

const titles: Record<Option, string> = {
  details: "Personal details", people: "People", statements: "Statements", password: "Change password", devices: "Sign out other devices", help: "Help and questions",
};
type SheetProps = { wallet: DemoWallet; email: string; onSend: (to: Party) => void; onDone: (message: string) => void };

/** Rendered outside the dark half, so it is the wallet's normal white sheet. */
export function ProfileSheet({ option, onClose, ...rest }: SheetProps & { option: Option | null; onClose: () => void }) {
  return (
    <BottomSheet isOpen={option !== null} onOpenChange={(o) => { if (!o) onClose(); }} label={option ? titles[option] : "Profile"} height="hug" className={w.sheet}>
      {option && <VStack gap={4} key={option}><Heading level={2} color="inherit">{titles[option]}.</Heading><Body option={option} {...rest} /></VStack>}
    </BottomSheet>
  );
}

function Body({ option, wallet, email, onSend, onDone }: SheetProps & { option: Option }) {
  if (option === "password") return <Password onDone={onDone} />;
  if (option === "devices") return <Devices onDone={onDone} />;
  if (option === "statements") return <Statements activity={wallet.activity} onDone={onDone} />;

  if (option === "people") {
    const people = peopleIn(wallet.activity);
    if (!people.length) return <Text color="inherit">No one yet. People show up here once you&apos;ve sent them money, or they&apos;ve sent you some.</Text>;
    return (
      <>
        <Text color="inherit">Choose someone to send them money.</Text>
        <ul className={w.rows}>{people.map((party) => (
          <li key={party.tag}><button type="button" className={w.row} aria-label={`Send money to ${party.name}`} onClick={() => onSend(party)}><Row icon="details" label={party.name} hint={showTag(party.tag)} /></button></li>
        ))}</ul>
      </>
    );
  }

  if (option === "help") return (
    <VStack gap={4}>
      {([
        ["I sent money to the wrong person", "Payments can't be undone. Use Request to ask them for the same amount back."],
        ["How do people pay me?", "Give them your FingerPay ID, your mobile number or your email. The money shows up in your balance straight away."],
        ["Someone asked me for money. Do I have to pay?", "No. Open the bell on Home and choose Pay or Decline. Nothing moves until you choose Pay."],
        ["Is this real money?", "No. FingerPay is a student prototype, and every balance and payment is simulated."],
      ] as const).map(([q, a]) => <Collapsible key={q} trigger={q} defaultIsOpen={false}><Text color="inherit">{a}</Text></Collapsible>)}
    </VStack>
  );

  const { profile } = wallet;
  const rows: [string, string][] = [
    ["Full name", profile.fullName], ["Mobile", profile.phone], ["Email", email],
    ["Date of birth", new Date(profile.dateOfBirth).toLocaleDateString("en-GB", { timeZone: "UTC", day: "numeric", month: "long", year: "numeric" })],
    ["Occupation", profile.occupation], ["Address", `${profile.address}, ${profile.city} ${profile.postalCode}`],
    ...(profile.accountType === "merchant" ? [["Business", profile.businessName], ["Category", profile.businessType], ["Shop address", `${profile.businessAddress}, ${profile.businessCity}`], ["NTN / Registration", profile.registrationNumber || "Not provided"]] as [string, string][] : []),
  ];
  return (
    <>
      <dl className={`${w.receipt} ${s.profile}`}>{rows.map(([k, v]) => <span key={k} className={s.pair}><dt>{k}</dt><dd>{v}</dd></span>)}</dl>
      <Text color="inherit">Something wrong? <Link className={s.link} href="/contact">Contact us</Link></Text>
    </>
  );
}

/** Runs one server action at a time and keeps its error on the sheet. */
function useAction() {
  const [busy, setBusy] = useState(false), [error, setError] = useState("");
  async function run(task: () => Promise<void>) {
    if (busy) return;
    setBusy(true); setError("");
    try { await task(); } catch (e) { setError(e instanceof Error ? e.message : "Could not finish this. Try again."); setBusy(false); }
  }
  return { busy, run, note: error && <p className={s.error} role="alert">{error}</p> };
}

function Password({ onDone }: Pick<SheetProps, "onDone">) {
  const [now, setNow] = useState(""), [next, setNext] = useState(""), [show, setShow] = useState(false);
  const { busy, run, note } = useAction();
  const checks = [["12 or more characters", next.length >= 12], ["Upper and lower case", /[a-z]/.test(next) && /[A-Z]/.test(next)], ["A number", /\d/.test(next)], ["A symbol", /[^A-Za-z0-9]/.test(next)]] as const;
  const ok = now.length > 0 && checks.every(([, met]) => met) && !busy;
  function submit(e: FormEvent) {
    e.preventDefault();
    if (ok) void run(async () => { await changePassword(now, next); onDone("Password changed. Other devices are signed out."); });
  }
  return (
    <form className={p.form} onSubmit={submit}>
      <TextInput label="Current password" type={show ? "text" : "password"} size="lg" width="100%" autoComplete="current-password" value={now} onChange={(v) => setNow(v.slice(0, 128))} />
      <TextInput label="New password" type={show ? "text" : "password"} size="lg" width="100%" autoComplete="new-password" value={next} onChange={(v) => setNext(v.slice(0, 128))} />
      <ul className={p.checks} aria-label="Password needs">{checks.map(([label, met]) => <li key={label} data-met={met} aria-label={`${label}: ${met ? "done" : "not yet"}`}>{label}</li>)}</ul>
      <Switch label="Show passwords" value={show} onChange={setShow} />
      {note}
      <button type="submit" className={w.chargeButton} aria-disabled={!ok}>{busy ? "Please wait…" : "Change password"}</button>
    </form>
  );
}

function Devices({ onDone }: Pick<SheetProps, "onDone">) {
  const { busy, run, note } = useAction();
  return (
    <>
      <Text color="inherit">You stay signed in here. Every other browser and phone has to sign in again. If someone may know your password, change it instead.</Text>
      {note}
      <button type="button" className={w.chargeButton} aria-disabled={busy} onClick={() => void run(async () => { await signOutOthers(); onDone("Other devices are signed out."); })}>{busy ? "Please wait…" : "Sign out other devices"}</button>
    </>
  );
}

function Statements({ activity, onDone }: Pick<SheetProps, "onDone"> & { activity: DemoWallet["activity"] }) {
  const months = [...new Set(activity.map((m) => statementMonth(m.createdAt)))];
  function download(month: string) {
    // The mark at the front makes Excel read names in Urdu correctly.
    const url = URL.createObjectURL(new Blob(["\uFEFF", statement(activity, month)], { type: "text/csv" }));
    Object.assign(document.createElement("a"), { href: url, download: `FingerPay ${month}.csv` }).click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    onDone(`${month} statement downloaded.`);
  }
  return (
    <>
      <Text color="inherit">{activity.length >= 100 ? "Covers your latest 100 payments." : "Every payment in and out."} Opens in Excel or Google Sheets.</Text>
      <ul className={w.rows}>{months.map((month) => {
        const count = activity.filter((m) => statementMonth(m.createdAt) === month).length;
        return <li key={month}><button type="button" className={w.row} aria-label={`Download ${month}`} onClick={() => download(month)}><Row icon="statements" label={month} hint={count === 1 ? "1 payment" : `${count} payments`} /></button></li>;
      })}</ul>
    </>
  );
}
