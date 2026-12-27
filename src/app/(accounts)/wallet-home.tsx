"use client";

import Image from "next/image";
import Link from "next/link";
import { useCallback, useEffect, useRef, useState, type PointerEvent, type ReactNode } from "react";
import { animate, AnimatePresence, motion, MotionConfig, useReducedMotion } from "motion/react";
import { BottomSheet } from "@astryxdesign/core/BottomSheet";
import { Button } from "@astryxdesign/core/Button";
import { VStack } from "@astryxdesign/core/Layout";
import { Heading, Text } from "@astryxdesign/core/Text";
import { Theme } from "@astryxdesign/core/theme";
import { themes } from "@/astryx-themes";
import type { DemoWallet } from "@/lib/fp/signup";
import { Coin } from "@/site/coin";
import { InkField } from "@/site/ink/ink";
import { Glyph, type GlyphName } from "../mobile/parts";
import w from "../mobile/wallet.module.css";
import { WalletFlow, type Flow } from "./wallet-flow";
import { ProfileOptions, ProfileSheet, type Option } from "./wallet-profile";
import { call, dateTime, fmt, paisa, showTag, spring, WalletError } from "./wallet-money";
import s from "./wallet-home.module.css";
import p from "./wallet-split.module.css";

// The signed-in customer and merchant wallet: the original card-stack wallet (docs/design/archive/wallet-v1) in the
// website's Paper & Ink look, on the real demo ledger: every figure here comes from /api/v1/account and /api/v1/wallet.

type Move = DemoWallet["activity"][number];
type Request = DemoWallet["requests"][number];

const tabs = ["Home", "Bills", "Activity", "Profile"] as const;
const tabGlyphs: Record<(typeof tabs)[number], GlyphName> = { Home: "home", Bills: "bill", Activity: "activity", Profile: "user" };
type Tab = (typeof tabs)[number];
const actions: { label: string; glyph: GlyphName }[] = [
  { label: "Send", glyph: "send" }, { label: "Receive", glyph: "request" }, { label: "Request", glyph: "plus" }, { label: "Pay bills", glyph: "bill" },
];
type CardId = "wallet" | "bank" | "month";  // the stylesheet's names for the ink, silver and white cards

function Shell({ children }: { children: ReactNode }) {
  return (
    <Theme theme={themes.fingerpay} mode="light">
      <MotionConfig reducedMotion="user">
        <main className={`${w.stage} ${s.full} ${p.split}`}><InkField />{children}</main>
      </MotionConfig>
    </Theme>
  );
}

export function WalletSkeleton() {
  return (
    <Shell>
      <section className={`${w.device} ${p.device}`} aria-busy="true" aria-label="Opening your wallet">
        <section data-tab="Home" className={`${w.scroll} ${p.scroll} ${s.skeleton}`}>
          <span className={s.boneHeader} /><span className={s.boneBalance} /><span className={s.boneCard} />
          <span className={s.boneActions}><i /><i /><i /><i /></span>
          <span className={s.boneRow} /><span className={s.boneRow} />
        </section>
      </section>
    </Shell>
  );
}

/** Counts to the new balance. The number shown at rest is always the server's exact string. */
function Balance({ value }: { value: string }) {
  const [shown, setShown] = useState(value);
  const last = useRef(value);
  const reduced = useReducedMotion();
  useEffect(() => {
    const from = Number(paisa(last.current)), to = Number(paisa(value));
    last.current = value;
    if (from === to) return;
    const run = animate(from, to, {
      duration: reduced ? 0 : 0.7, ease: [0.23, 0.8, 0.22, 1],
      onUpdate: (v) => { const p = BigInt(Math.round(v)); setShown(`${p / 100n}.${String(p % 100n).padStart(2, "0")}`); },
      onComplete: () => setShown(value),
    });
    return () => run.stop();
  }, [value, reduced]);
  const [whole, cents] = fmt(shown).split(".");
  return <><span className={w.currency}>PKR </span>{whole}<small>.{cents}</small></>;
}

function MoveRow({ move, hidden, onOpen }: { move: Move; hidden: boolean; onOpen: () => void }) {
  const credit = !move.amount.startsWith("-");
  return (
    <button type="button" className={w.row} onClick={onOpen}>
      <span className={w.rowIcon} data-credit={credit}><Glyph name={move.kind === "bill" ? "bill" : credit ? "request" : "send"} /></span>
      <span className={w.rowCopy}>
        <strong className={s.clip}>{move.label}</strong>
        <small>{move.kind === "bill" ? "Bill" : move.kind === "credit" ? "Demo credit" : credit ? "Received" : "Sent"} · {dateTime(move.createdAt)}</small>
      </span>
      <span className={`${w.rowAmount} ${p.money}`}>{hidden ? "••••" : `${credit ? "+" : "−"}PKR ${fmt(move.amount)}`}</span>
    </button>
  );
}

// "Hide amounts" is remembered on this device. The wallet only ever renders in the browser, after it has loaded.
const HIDE = "fp-hide-amounts";
function readHidden() { try { return localStorage.getItem(HIDE) === "1"; } catch { return false; } }
function saveHidden(hidden: boolean) { try { localStorage.setItem(HIDE, hidden ? "1" : "0"); } catch { /* private window: lasts until closed */ } }

export function WalletHome({ initial, email, onSignOut, signOutError }: {
  initial: DemoWallet; email: string; onSignOut: () => void; signOutError: string;
}) {
  const [wallet, setWallet] = useState(initial);
  const [tab, setTab] = useState<Tab>("Home");
  const [order, setOrder] = useState<CardId[]>(["wallet", "bank", "month"]);
  const [flipped, setFlipped] = useState(false);
  const [hidden, setHiddenNow] = useState(readHidden);
  const [flow, setFlow] = useState<Flow | null>(null);
  const [sheet, setSheet] = useState<"Receive" | "Requests" | null>(null);
  const [detail, setDetail] = useState<Move | null>(null);
  const [option, setOption] = useState<Option | null>(null);
  const [answering, setAnswering] = useState<string | null>(null);
  const [toast, setToast] = useState<{ id: number; text: string } | null>(null);
  const scroll = useRef<HTMLElement>(null);
  const opener = useRef<HTMLElement | null>(null);
  const dragging = useRef(false);
  const newest = useRef(initial.activity[0]?.id);
  const reducedMotion = useReducedMotion();

  const { profile } = wallet;
  const merchant = profile.accountType === "merchant";
  const initials = (merchant ? profile.businessName : profile.fullName).split(/\s+/).slice(0, 2).map((x) => [...x][0]).join("").toUpperCase();
  const incoming = wallet.requests.filter((r) => r.incoming);
  const active = order[0];

  function setHidden(next: boolean) { setHiddenNow(next); saveHidden(next); }
  const announce = useCallback((text: string) => setToast((t) => ({ id: (t?.id ?? 0) + 1, text })), []);
  const accept = useCallback((next: DemoWallet) => { newest.current = next.activity[0]?.id; setWallet(next); }, []);

  useEffect(() => {
    if (!toast) return;
    const timer = window.setTimeout(() => setToast(null), 3500);
    return () => window.clearTimeout(timer);
  }, [toast]);

  // Money can arrive at any time: look again every 15 s while the wallet is on screen, and on return to the tab.
  useEffect(() => {
    if (flow || answering) return;
    let live = true;
    const refresh = async () => {
      if (document.visibilityState !== "visible") return;
      try {
        const { wallet: next } = await call<{ wallet: DemoWallet }>("/api/v1/account");
        if (!live || !next) return;
        const top = next.activity[0];
        if (top && top.id !== newest.current && !top.amount.startsWith("-")) announce(`PKR ${fmt(top.amount)} from ${top.label}`);
        accept(next);
      } catch (error) {
        if (live && error instanceof WalletError && error.status === 401) window.location.reload();
        // Offline or busy: keep the last figures and try again on the next tick.
      }
    };
    const timer = window.setInterval(refresh, 15_000);
    document.addEventListener("visibilitychange", refresh);
    return () => { live = false; window.clearInterval(timer); document.removeEventListener("visibilitychange", refresh); };
  }, [flow, answering, accept, announce]);

  function open(next: Flow) {
    const from = document.activeElement as HTMLElement | null;
    opener.current = from?.closest("dialog") ? null : from;  // a button inside a sheet is gone when the flow ends
    setSheet(null);
    setFlow(next);
  }
  function close() {
    setFlow(null);
    requestAnimationFrame(() => (opener.current ?? scroll.current?.querySelector("button"))?.focus({ preventScroll: true }));
  }
  function navigate(next: Tab) { setTab(next); scroll.current?.scrollTo({ top: 0 }); }
  function runAction(label: string) {
    if (label === "Send") open({ kind: "send" });
    if (label === "Receive") setSheet("Receive");
    if (label === "Request") open({ kind: "request" });
    if (label === "Pay bills") navigate("Bills");
  }
  function selectCard(id: CardId) { setOrder((current) => [id, ...current.filter((card) => card !== id)]); setFlipped(false); }
  async function copyTag() {
    try { await navigator.clipboard.writeText(showTag(wallet.tag)); announce("FingerPay ID copied."); }
    catch { announce("Could not copy. Press and hold the ID to select it."); }
  }
  async function shareTag() {
    const text = `Send me money on FingerPay. My FingerPay ID is ${showTag(wallet.tag)}.`;
    if (!navigator.share) return copyTag();
    try { await navigator.share({ text }); } catch { /* closed the share sheet */ }
  }
  async function answer(request: Request, action: "decline" | "cancel") {
    if (answering) return;
    setAnswering(request.id);
    try {
      accept((await call<{ wallet: DemoWallet }>("/api/v1/wallet", { action, request: request.id })).wallet);
      announce(action === "decline" ? "Request declined." : "Request cancelled.");
    } catch (error) {
      announce(error instanceof Error ? error.message : "Could not update the request.");
    } finally { setAnswering(null); }
  }
  function spotlight(e: PointerEvent<HTMLElement>) {
    if (e.pointerType !== "mouse") return;
    const box = e.currentTarget.getBoundingClientRect();
    e.currentTarget.style.setProperty("--x", `${e.clientX - box.left}px`);
    e.currentTarget.style.setProperty("--y", `${e.clientY - box.top}px`);
  }

  const secret = (value: string) => (hidden ? "••••••" : value);
  const cards: Record<CardId, { title: string; value: string; unit?: string; label: string; back: [string, string][] }> = {
    wallet: { title: merchant ? "Shop wallet" : "My wallet", value: showTag(wallet.tag), label: `FingerPay ID · ${merchant ? profile.businessName : profile.fullName}`,
      back: [["FingerPay ID", showTag(wallet.tag)], ["Balance", `PKR ${secret(fmt(wallet.balance))}`]] },
    bank: { title: "Money in", unit: "PKR", value: secret(fmt(wallet.monthIn)), label: "Received this month",
      back: [["In", `PKR ${secret(fmt(wallet.monthIn))}`], ["Open requests", String(wallet.requests.length - incoming.length)]] },
    month: { title: "Money out", unit: "PKR", value: secret(fmt(wallet.monthOut)), label: "Sent and paid this month",
      back: [["Out", `PKR ${secret(fmt(wallet.monthOut))}`], ["Waiting for you", String(incoming.length)]] },
  };
  const requestRow = (r: Request) => (
    <motion.li key={r.id} layout exit={{ opacity: 0, height: 0 }} transition={{ duration: 0.2 }} className={s.request}>
      <span className={w.rowCopy}>
        <strong className={s.clip}>{r.incoming ? `${r.party.name} asks you for` : `You asked ${r.party.name} for`}</strong>
        <small>{showTag(r.party.tag)} · {dateTime(r.createdAt)}</small>
      </span>
      <span className={`${w.rowAmount} ${p.money}`}>PKR {fmt(r.amount)}</span>
      <span className={s.requestActions}>
        {r.incoming && <button type="button" data-primary="true" disabled={!!answering} onClick={() => open({ kind: "pay", request: r })}>Pay</button>}
        <button type="button" disabled={!!answering} aria-label={`${r.incoming ? "Decline" : "Cancel"} request, ${r.party.name}, PKR ${fmt(r.amount)}`} onClick={() => answer(r, r.incoming ? "decline" : "cancel")}>
          {answering === r.id ? "Please wait…" : r.incoming ? "Decline" : "Cancel"}
        </button>
      </span>
    </motion.li>
  );

  return (
    <Shell>
      <section className={`${w.device} ${p.device}`} aria-label="FingerPay wallet">
        <section className={`${w.scroll} ${p.scroll}`} data-tab={tab} ref={scroll} aria-label={`${tab} screen`} inert={!!flow}>
          <header className={w.header}>
            <button className={w.avatar} type="button" onClick={() => navigate("Profile")} aria-label="Open your profile">{initials}</button>
            <button type="button" className={`${w.bell} ${s.bell}`} aria-label={incoming.length ? `Requests, ${incoming.length} waiting for you` : "Requests"} onClick={() => setSheet("Requests")}>
              <Glyph name="bell" />{incoming.length > 0 && <span className={s.badge} aria-hidden="true">{incoming.length}</span>}
            </button>
          </header>

          <section className={w.noticeArea} aria-live="polite" aria-atomic="true">
            <AnimatePresence initial={false}>
              {toast && (
                <motion.p className={w.notice} key={toast.id} initial={{ opacity: 0, y: -7 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }} transition={{ duration: 0.2 }}>
                  {toast.text}
                </motion.p>
              )}
            </AnimatePresence>
          </section>

          <section className={`${w.balanceLabel} ${p.lead}`}>
            <Heading color="inherit" level={1}>{{ Home: "Total balance", Activity: "Total balance", Bills: "You can pay up to", Profile: "Your FingerPay ID" }[tab]}</Heading>
            {tab !== "Profile" && (
            <button type="button" className={w.eye} onClick={() => setHidden(!hidden)} aria-label={hidden ? "Show amounts" : "Hide amounts"}>
              <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.65" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                <path d="M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6-10-6-10-6Z M15 12a3 3 0 1 0-6 0 3 3 0 0 0 6 0Z" />
                <motion.path d="m3 3 18 18" initial={false} animate={{ pathLength: hidden ? 1 : 0, opacity: hidden ? 1 : 0 }} transition={{ duration: 0.3 }} />
              </svg>
            </button>
            )}
          </section>

          {tab === "Home" ? (
            <>
              <section className={w.balance} aria-label="Balance">
                <p className={`${w.amount} ${p.money}`} aria-label={hidden ? "Balance hidden" : `PKR ${fmt(wallet.balance)}`}>
                  {hidden ? "••••••" : <Balance value={wallet.balance} />}
                </p>
                <p className={`${w.delta} ${s.month}`}>{hidden ? "This month hidden" : <><Glyph name="request" /><strong className={p.money}>+PKR {fmt(wallet.monthIn)}</strong> in · <b className={p.money}>−PKR {fmt(wallet.monthOut)}</b> out this month</>}</p>
              </section>

              <section className={`${w.deck} ${p.deck}`} aria-label="Wallet cards">
                {(Object.keys(cards) as CardId[]).map((id) => {
                  const front = id === active, isFlipped = front && flipped, card = cards[id];
                  return (
                    <motion.button key={id} type="button" initial={false} layout={reducedMotion ? false : "position"} className={w.card}
                      data-card={id} data-slot={2 - order.indexOf(id)} data-flipped={isFlipped} transition={spring}
                      aria-label={front ? `${card.title}: ${card.unit ?? ""} ${card.value}. ${isFlipped ? card.back.map((b) => b.join(" ")).join(", ") : "Show details"}` : `Show ${card.title}`}
                      drag={front ? "x" : false} dragConstraints={{ left: 0, right: 0 }} dragElastic={reducedMotion ? 0 : 0.32} dragMomentum={false}
                      onPointerMove={spotlight}
                      onDragStart={() => { dragging.current = true; }}
                      onDragEnd={(_, { offset, velocity }) => {
                        if (Math.abs(offset.x) > 36 || Math.abs(velocity.x) > 420) selectCard(order[offset.x < 0 ? 1 : 2]);
                        requestAnimationFrame(() => { dragging.current = false; });
                      }}
                      onClick={() => { if (dragging.current) return; if (front) setFlipped(!flipped); else selectCard(id); }}>
                      <span className={w.flipper}>
                        <span className={w.cardFace} aria-hidden="true">
                          <span className={w.sheen} /><span className={s.spot} />
                          <span className={w.cardHeader}>
                            <Image src="/brand/fingerpay-wordmark.svg" alt="" width={93} height={21} className={w.wordmark} loading="eager" draggable={false} />
                            <span className={w.cardName}>{card.title}</span>
                            <span className={`${w.edgeFigure} ${card.unit ? p.money : ""}`}>{card.unit} {card.value}</span>
                          </span>
                          <span className={w.cardMark}><Coin id={`coin-${id}`} /></span>
                          <span className={w.cardFooter}>
                            <span className={s.footerCopy}><strong className={card.unit && p.money}>{card.unit && <small className={w.cardUnit}>{card.unit} </small>}{card.value}</strong><small className={s.clip}>{card.label}</small></span>
                            <Glyph name="contactless" />
                          </span>
                        </span>
                        <span className={w.cardBack} aria-hidden="true">
                          <span className={w.strip} />
                          <span className={w.cardDetails}>{card.back.map(([k, v]) => <span key={k}>{k} <strong className={v.startsWith("PKR") ? p.money : undefined}>{v}</strong></span>)}</span>
                        </span>
                      </span>
                    </motion.button>
                  );
                })}
              </section>

              <section className={`${p.lower} ${p.underCard}`}>
              <section className={w.actions} aria-label="Wallet actions">
                {actions.map((a, i) => (
                  <button type="button" className={w.action} key={a.label} onClick={() => runAction(a.label)}>
                    <span className={w.actionIcon} data-primary={i === 0}><Glyph name={a.glyph} /></span>{a.label}
                  </button>
                ))}
              </section>

              {incoming.length > 0 && (
                <section className={w.activity} aria-label="Requests waiting for you">
                  <Heading level={2} color="inherit" className={w.sectionTitle}>Waiting for you</Heading>
                  <ul className={w.rows}><AnimatePresence initial={false}>{incoming.slice(0, 2).map(requestRow)}</AnimatePresence></ul>
                </section>
              )}

              <section className={w.activity} aria-label="Recent activity">
                <header className={w.activityHeader}>
                  <Heading level={2} color="inherit" className={w.sectionTitle}>Recent activity</Heading>
                  <button type="button" className={w.textButton} onClick={() => navigate("Activity")}>See all</button>
                </header>
                <ul className={w.rows}>
                  {wallet.activity.slice(0, 4).map((m) => <motion.li key={m.id} layout="position"><MoveRow move={m} hidden={hidden} onOpen={() => setDetail(m)} /></motion.li>)}
                </ul>
              </section>
              </section>
            </>
          ) : (
            <section className={p.titleUpper}>
              {tab === "Profile" ? <section className={p.idBlock}>
                <p className={s.tag}>{showTag(wallet.tag)}</p>
                <section className={p.idButtons}>
                  <Button label="Copy ID" variant="secondary" onClick={copyTag} />
                  <Button label="Share ID" variant="secondary" onClick={shareTag} />
                </section>
              </section> : (
                <section className={w.balance} aria-label="Balance">
                  <p className={`${w.amount} ${p.money}`}>{hidden ? "••••••" : <Balance value={wallet.balance} />}</p>
                </section>
              )}
              <Heading level={2} color="inherit" className={`${w.screenTitle} ${p.seamTitle}`}>{tab === "Bills" ? "Pay a bill" : tab}.</Heading>
            </section>
          )}

          {tab === "Bills" && (
            <section className={`${p.lower} ${p.underTitle}`}>
              <Text color="inherit" className={s.lead}>Billers are simulated. Paying one uses demo money and settles no real bill.</Text>
              <ul className={w.rows}>
                {wallet.billers.map((b) => (
                  <li key={b.code}>
                    <button type="button" className={w.row} onClick={() => open({ kind: "bill", biller: b })}>
                      <span className={w.rowIcon}><Glyph name={b.category} /></span>
                      <span className={w.rowCopy}><strong>{b.name}</strong><small>{b.category === "mobile" ? "Mobile top-up" : b.category[0].toUpperCase() + b.category.slice(1)}</small></span>
                      <span className={s.go}><Glyph name="back" /></span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          )}

          {tab === "Activity" && (
            <section className={`${p.lower} ${p.underTitle}`}><ul className={w.rows}>
              {wallet.activity.map((m) => <li key={m.id}><MoveRow move={m} hidden={hidden} onOpen={() => setDetail(m)} /></li>)}
            </ul></section>
          )}

          {tab === "Profile" && (
            <section className={`${p.lower} ${p.underTitle}`}><VStack gap={4}>
              <ProfileOptions wallet={wallet} hidden={hidden} onHidden={setHidden} onOpen={setOption} />
              {merchant && <Link className={s.link} href="/mobile">Open the shop terminal demo</Link>}
              {signOutError && <p className={s.error} role="alert">{signOutError}</p>}
              <button type="button" className={w.ghostButton} onClick={onSignOut}>Sign out</button>
              <Text color="inherit" className={s.lead}>FingerPay is a student prototype. All balances, transfers and bill payments are simulated and have no cash value.</Text>
            </VStack></section>
          )}
        </section>

        <nav className={`${w.dock} ${p.dock}`} aria-label="Wallet navigation" inert={!!flow}>
          {tabs.map((t) => (
            <button type="button" key={t} aria-current={tab === t ? "page" : undefined} onClick={() => navigate(t)}>
              {tab === t && <motion.span layoutId="active-tab" className={w.activeTab} transition={spring} aria-hidden="true" />}
              <Glyph name={tabGlyphs[t]} />{t}
            </button>
          ))}
        </nav>

        <AnimatePresence>
          {flow && <WalletFlow key="flow" flow={flow} wallet={wallet} onWallet={accept} onClose={close} />}
        </AnimatePresence>

        <BottomSheet isOpen={sheet === "Receive"} onOpenChange={(o) => { if (!o) setSheet(null); }} label="Receive money" height="hug" className={w.sheet}>
          <VStack gap={3}>
            <Heading level={2} color="inherit">Receive money.</Heading>
            <Text color="inherit">Give this ID to the person paying you. They can also use your mobile number or email.</Text>
            <p className={s.tag}>{showTag(wallet.tag)}</p>
            <button type="button" className={w.chargeButton} onClick={shareTag}>Share my ID</button>
            <Button label="Copy ID" variant="secondary" onClick={copyTag} />
            <Button label="Request an amount instead" variant="ghost" onClick={() => open({ kind: "request" })} />
          </VStack>
        </BottomSheet>

        <BottomSheet isOpen={sheet === "Requests"} onOpenChange={(o) => { if (!o) setSheet(null); }} label="Requests" height="hug" className={w.sheet}>
          <VStack gap={3}>
            <Heading level={2} color="inherit">Requests.</Heading>
            <ul className={w.rows}><AnimatePresence initial={false}>{wallet.requests.map(requestRow)}</AnimatePresence></ul>
            {wallet.requests.length === 0 && (
              <motion.p initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.22, delay: 0.2 }}>
                Nothing is waiting. When someone asks you for money, it shows up here.
              </motion.p>
            )}
            <Button label="Request money" variant="secondary" onClick={() => open({ kind: "request" })} />
          </VStack>
        </BottomSheet>

        <BottomSheet isOpen={detail !== null} onOpenChange={(o) => { if (!o) setDetail(null); }} label="Payment details" height="hug" className={w.sheet}>
          {detail && (
            <VStack gap={3}>
              <Heading level={2} color="inherit"><b className={p.money}>{detail.amount.startsWith("-") ? "−" : "+"}PKR {fmt(detail.amount)}</b></Heading>
              <dl className={w.receipt}>
                <dt>{detail.kind === "bill" ? "Biller (simulated)" : detail.kind === "credit" ? "Source" : detail.amount.startsWith("-") ? "To" : "From"}</dt><dd>{detail.label}</dd>
                {detail.party && <><dt>FingerPay ID</dt><dd>{showTag(detail.party.tag)}</dd></>}
                {detail.referenceLast4 && <><dt>Reference</dt><dd>••{detail.referenceLast4}</dd></>}
                <dt>Date</dt><dd>{dateTime(detail.createdAt)}</dd>
                <dt>Balance after</dt><dd className={p.money}>PKR {fmt(detail.balanceAfter)}</dd>
                <dt>Payment no.</dt><dd>{detail.id.slice(0, 8).toUpperCase()}</dd>
              </dl>
              {detail.party && <Button label={`Send to ${detail.party.name}`} variant="secondary" onClick={() => { const to = detail.party!; setDetail(null); open({ kind: "send", to }); }} />}
            </VStack>
          )}
        </BottomSheet>

        <ProfileSheet option={option} wallet={wallet} email={email} onClose={() => setOption(null)}
          onSend={(to) => { setOption(null); open({ kind: "send", to }); }} onDone={(message) => { setOption(null); announce(message); }} />
      </section>
    </Shell>
  );
}
