import type { Metadata } from "next";
import { connection } from "next/server";
import { Theme } from "@astryxdesign/core/theme";
import { themes } from "../../astryx-themes";
import { Wallet } from "./wallet";
import Link from "next/link";
import styles from "./wallet.module.css";

export const metadata: Metadata = { title: "FingerPay · Mobile prototype" };

export default async function MobilePage() {
  await connection(); // The request supplies the nonce used by the app's CSP.
  return (
    <Theme theme={themes.fingerpay} mode="light">
      <nav aria-label="FingerPay accounts" className={styles.links}>
        <Link href="/signup">Create an account</Link>
        <Link href="/customer">Customer wallet</Link>
        <Link href="/merchant">Merchant wallet</Link>
      </nav>
      <Wallet />
    </Theme>
  );
}
