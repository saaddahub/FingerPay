import { z } from "zod";

const text = (min: number, max: number) => z.string().trim().min(min).max(max);
const dateOfBirth = z.string().regex(/^\d{4}-\d{2}-\d{2}$/).refine((v) => {
  const date = new Date(`${v}T00:00:00Z`);
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === v && v >= "1900-01-01" && date < new Date();
}, "Enter a valid date of birth in the past.");

const personal = {
  fullName: text(2, 120),
  phone: z.string().trim().regex(/^(?:\+92|0)3\d{9}$/, "Enter a Pakistani mobile number, e.g. 03001234567."),
  dateOfBirth,
  address: text(5, 240),
  city: text(2, 80),
  postalCode: z.string().trim().regex(/^\d{5}$/, "Enter a five-digit postal code."),
  occupation: text(2, 80),
  consent: z.literal(true),
};

export const signupProfileSchema = z.discriminatedUnion("accountType", [
  z.strictObject({ accountType: z.literal("customer"), ...personal }),
  z.strictObject({
    accountType: z.literal("merchant"), ...personal,
    businessName: text(2, 120),
    businessType: text(2, 80),
    businessAddress: text(5, 240),
    businessCity: text(2, 80),
    registrationNumber: text(0, 60),
  }),
]);

export type SignupProfile = z.infer<typeof signupProfileSchema>;
type Party = { name: string; tag: string };
export type DemoWallet = {
  profile: SignupProfile;
  balance: string;
  currency: "PKR";
  demo: true;
  tag: string;
  monthIn: string;
  monthOut: string;
  /** Newest first; amounts are signed (+ in, - out). */
  activity: { id: string; kind: "credit" | "transfer" | "bill"; label: string; party: Party | null; referenceLast4: string | null; amount: string; balanceAfter: string; createdAt: string }[];
  /** Open requests only. incoming = someone is asking this wallet to pay. */
  requests: { id: string; incoming: boolean; amount: string; party: Party; createdAt: string }[];
  billers: { code: string; name: string; category: "electricity" | "gas" | "internet" | "mobile"; referenceLabel: string; referenceDigits: number }[];
};

/** What other people see: a shop's name, or "Ayesha K." for a person. */
export function partyName(profile: SignupProfile): string {
  if (profile.accountType === "merchant") return profile.businessName;
  const [first, ...rest] = profile.fullName.split(/\s+/);
  return rest.length ? `${first} ${[...rest.at(-1)!][0].toUpperCase()}.` : first;
}

/** Shown as "K7QM 2XPD"; typed with or without spaces, in any case. */
export const walletTag = z.string().transform((v) => v.replace(/[\s-]/g, "").toUpperCase()).pipe(z.string().regex(/^[2-9A-HJ-NP-Z]{8}$/));
/** "+92 300 1234567" and "0300-1234567" are the same mobile: 03001234567. */
export const normalizePhone = (v: string) => v.replace(/[\s()-]/g, "").replace(/^(?:\+|00)92/, "0");
const mobile = z.string().transform(normalizePhone).pipe(z.string().regex(/^03\d{9}$/));
const email = z.string().trim().toLowerCase().pipe(z.email().max(254));
const amount = z.string().regex(/^(?:0|[1-9]\d{0,5})(?:\.\d{1,2})?$/);
export const walletActionSchema = z.discriminatedUnion("action", [
  // The three never overlap: an ID has no 0 or 1, a mobile starts with 03, an email has an @.
  z.strictObject({ action: z.literal("find"), to: z.union([walletTag, mobile, email]) }),
  z.strictObject({ action: z.literal("send"), key: z.uuid(), to: walletTag, amount }),
  z.strictObject({ action: z.literal("request"), key: z.uuid(), to: walletTag, amount }),
  z.strictObject({ action: z.literal("bill"), key: z.uuid(), biller: z.string().max(30), reference: z.string().regex(/^\d{6,20}$/), amount }),
  z.strictObject({ action: z.enum(["pay", "decline", "cancel"]), request: z.uuid() }),
]);
export type WalletAction = z.input<typeof walletActionSchema>;

const strongPassword = (v: string) => v.length >= 12 && /[a-z]/.test(v) && /[A-Z]/.test(v) && /\d/.test(v) && /[^A-Za-z0-9]/.test(v);
export const passwordChangeSchema = z.strictObject({ password: z.string().min(1).max(128), next: z.string().max(128).refine(strongPassword) });

export const credentialsSchema = z.strictObject({
  action: z.enum(["signup", "login", "verify", "resend"]),
  email: z.email().max(254),
  password: z.string().min(1).max(128),
  code: z.string().trim().regex(/^\d{6}$/, "Enter the 6-digit verification code from your email.").optional(),
}).superRefine((v, ctx) => {
  if ((v.action === "signup" || v.action === "resend" || v.action === "verify") && !strongPassword(v.password)) {
    ctx.addIssue({ code: "custom", path: ["password"], message: "Use at least 12 characters, including uppercase, lowercase, a number and a symbol." });
  }
  if (v.action === "verify" && !v.code) {
    ctx.addIssue({ code: "custom", path: ["code"], message: "Enter the 6-digit verification code from your email." });
  }
});
