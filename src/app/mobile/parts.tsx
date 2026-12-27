import styles from "./wallet.module.css";

// Icons and the brand mark, shared by the terminal demo and the signed-in wallet.
const glyphs = {
  bell: "M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M10 21h4",
  eye: "M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6-10-6-10-6Z M15 12a3 3 0 1 0-6 0 3 3 0 0 0 6 0Z",
  eyeOff: "m3 3 18 18M10.6 10.7a2 2 0 0 0 2.7 2.7M9 6.4A11 11 0 0 1 12 6c6.4 0 10 6 10 6a13 13 0 0 1-2.2 2.6M6.2 7.6A15 15 0 0 0 2 12s3.6 6 10 6a10 10 0 0 0 4.4-1",
  send: "M6 18 18 6M7 6h11v11",
  request: "M18 6 6 18M6 7v11h11",
  plus: "M12 5v14M5 12h14",
  thumb: "M12 3a6 6 0 0 1 6 6v4M6 13V9a6 6 0 0 1 3-5.2M9 21v-8a3 3 0 0 1 6 0v3M12 13v8M15 19v2",
  refresh: "M20 11a8 8 0 1 0-2.3 5.7M20 5v6h-6",
  export: "M12 4v11m0 0-4-4m4 4 4-4M5 19h14",
  more: "M6 12h.01M12 12h.01M18 12h.01",
  home: "m3 11 9-8 9 8M5 10v10h5v-6h4v6h5V10",
  sell: "M5 4h14v16H5zM8 8h8M8 12h2m2 0h2m2 0h0M8 16h2m2 0h2",
  activity: "M6 3h12a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Zm2 5h8m-8 4h8m-8 4h5",
  settings: "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6Zm7-3 2-1.6-2-3.4-2.4 1a7.5 7.5 0 0 0-2-1.2L14.5 3h-5l-.4 2.8a7.5 7.5 0 0 0-2 1.2l-2.4-1-2 3.4L4.7 12l-2 1.6 2 3.4 2.4-1a7.5 7.5 0 0 0 2 1.2l.4 2.8h5l.4-2.8a7.5 7.5 0 0 0 2-1.2l2.4 1 2-3.4Z",
  contactless: "M6 9c1.8 1.5 1.8 4.5 0 6m4-8c2.9 2.7 2.9 7.3 0 10m4-12c4 3.8 4 10.2 0 14",
  check: "M5 12.5l4.5 4.5L19 7.5",
  cross: "M6 6l12 12M18 6 6 18",
  back: "M15 6l-6 6 6 6M9 12h11",
  swap: "M7 7h11l-3-3M17 17H6l3 3",
  bill: "M6 3h12v18l-3-2-3 2-3-2-3 2V3Zm3 5h6m-6 4h6",
  electricity: "M13 3 5 14h6l-1 7 8-11h-6l1-7Z",
  gas: "M12 3c1 4 5 5.5 5 10.5a5 5 0 0 1-10 0c0-2 1-3.5 2-4.5.3 1.5 1 2.2 1.8 2.5C10.5 8.5 10.5 5.5 12 3Z",
  internet: "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18ZM3 12h18M12 3c3.5 4 3.5 14 0 18M12 3c-3.5 4-3.5 14 0 18",
  mobile: "M8 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Zm3 15h2",
  copy: "M9 9h11v11H9zM5 15H4V4h11v1",
  user: "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8ZM4 21a8 8 0 0 1 16 0",
  undo: "M9 7 5 11l4 4M5 11h9a5 5 0 0 1 0 10h-2",
} as const;

export type GlyphName = keyof typeof glyphs;

export function Glyph({ name }: { name: GlyphName }) {
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.65" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d={glyphs[name]} />
    </svg>
  );
}

// The FingerPay arches (brand mark) as the charge gauge: drains while waiting, sweeps while checking.
const ARCHES = ["M-59 125V0A59 59 0 0 1 59 0V73", "M-118 86V0A118 118 0 0 1 118 0V152", "M-177 47V0A177 177 0 0 1 177 0V99", "M-200.14 -125.06A236 236 0 0 1 200.14 -125.06", "M0 -7V139"];
export function Arches({ state }: { state: "waiting" | "checking" | "settled" | "declined" }) {
  return (
    <svg className={styles.arches} data-state={state} viewBox="-214.13 -252.5 428.26 404.5" aria-hidden="true" focusable="false">
      <g>{ARCHES.map((d, i) => <path key={i} d={d} pathLength={1} data-arch={i} />)}</g>
      <g className={styles.archSweep}>{ARCHES.map((d, i) => <path key={i} d={d} pathLength={1} />)}</g>
    </svg>
  );
}
