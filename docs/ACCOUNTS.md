# Customer and merchant demo accounts

The website exposes `/signup`, `/customer` and `/merchant`. The marketing navigation and `/mobile` terminal demo both link to account creation. Android builds two apps, FingerPay Customer and FingerPay Merchant, with different application IDs and isolated session storage.

Signup has two steps: Supabase email/password registration, then an authenticated profile form. If email confirmation is enabled, confirm the email and sign in to finish the second step. Unfinished users can sign in later and resume setup. No personal profile is stored in browser local storage or Auth metadata.

Both roles provide full name, Pakistani mobile number, date of birth, occupation, home address, city and postal code. Merchants additionally provide business name, business type, business address and city, with an optional registration number/NTN. The user acknowledges that the stored profile and credit are for the demo. The form asks for sample details, not real bank credentials, CNIC scans or fingerprints. It does not perform identity verification.

## Backend rollout

1. Apply `supabase/migrations/20261121000100_fp_signup.sql` to the target demo database through the normal migration workflow. It adds private profile and signup-credit tables; it does not modify existing bank accounts or payments.
2. Enable email/password signup in that demo project's Supabase Auth settings. `supabase/config.toml` enables it for local stacks only; it does not change a hosted project. Keep hosted email confirmation and provider rate limits enabled. The UI handles confirmation by asking the user to confirm and then sign in.
3. Run the web server with the existing database role and encryption keys. Set `FP_DEMO_SIGNUP=true` to enable the demo wallets independently of simulated fingerprint checkout. Local setups that omit the flag inherit `FP_DEMO_MODE`.
4. Apply `supabase/migrations/20261227000100_fp_demo_wallet.sql` **before** deploying the web code that uses it: the new code reads columns and functions that only exist after it. Code deployed before the migration keeps working after it. It opens a wallet with its PKR 200 for every existing signup.
5. Apply `supabase/migrations/20261227000200_fp_wallet_contacts.sql`, also **before** deploying the code that uses it. An account that existed before it can be found by phone number once its owner has opened the wallet again; email works at once.
6. Build the Android variants using the commands in `android/README.md`, pointing them at that same backend.

No hosted migration or Auth setting is applied automatically by this code change. Existing accounts and encryption keys must be retained.

## Credit and access rules

- Profile completion credits PKR 200 once per Supabase Auth account, for either role. One account has one role; switching apps does not create a second credit.
- The database transaction writes the encrypted profile and immutable bonus entry together. Primary keys serialize duplicate/concurrent requests. Retrying preserves the original details and credit.
- Demo money can be sent to another demo wallet, requested, and used to pay simulated billers. It can never be withdrawn or reach a bank account: it sits in the ledger in its own account kinds (`DEMO_WALLET`, `DEMO_BILLER`, `DEMO_ISSUANCE`), and `fp.wallet_move` refuses any other kind.
- Every payment is one balanced journal posted by `fp.post_journal`, carries a client-made UUID key so a retry or double tap pays once, and cannot overdraw a wallet. The payer is always the signed-in user, never a value from the request.
- People find each other by **FingerPay ID** (a random 8-character code), **mobile number** or **email**. The sender sees a first name and initial, or the shop name, before paying, and the payment itself always goes to the ID.
- Emails count only once confirmed. Mobile numbers are not verified, so the sender is told to check the name, and a number used by more than one wallet is refused rather than guessed. Only an HMAC of the number is searchable (SPEC §4.3). Numbers and emails travel in the request body, never the URL, and each user can look up 20 an hour to slow down guessing.
- Billers are simulated. Only the last 4 digits of a bill reference are stored.
- Personal/business details are AES-GCM encrypted with the existing server keyring, bound to the profile's Auth user ID. The server verifies the Supabase session on each read/write. Clients cannot supply an owner ID, balance or staff role.
- `PATCH /api/v1/session` changes the password: same origin only, the current password is checked again, and every other session ends. `DELETE /api/v1/session?scope=others` signs out every other session.
- Self-service merchants do not become `fp.staff`; terminal access still requires the existing provisioning process. Existing merchant staff retain their Android terminal screens.
- This is a per-account demo promotion, not verified-person uniqueness. A real-money promotion would require identity verification and an abuse/funding policy before implementation.

## Verification

`npm run test:unit` covers profile/credential validation. `npm run test:db` covers retries, fixed credit, profile immutability on retries, restricted access, separation from the bank ledger, and the wallet's sends, requests, bills, double taps and overdrafts. `npm run test:http` includes local-stack signup tests using both cookie and bearer sessions, including concurrent completion, and moves money between the two new wallets; it deliberately skips creating test users on hosted Supabase projects. Android unit tests check customer request serialization and separate application identities.
