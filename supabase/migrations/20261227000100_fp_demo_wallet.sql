-- Self-service demo wallets move simulated money: send, request, pay (simulated) bills.
-- Demo money lives in the same ledger but only ever moves between DEMO_* accounts, so it never
-- touches a bank customer, a merchant account or fee income. Issued from DEMO_ISSUANCE.
BEGIN;

-- ── Ledger: new account and journal kinds ──────────────────────────────────────────────────
DO $$ DECLARE c record; BEGIN
  FOR c IN SELECT conname, conrelid::regclass::text AS tbl FROM pg_constraint
           WHERE contype = 'c' AND (
             (conrelid = 'fp.accounts'::regclass AND pg_get_constraintdef(oid) LIKE '%OPENING_EQUITY%') OR
             (conrelid = 'fp.journals'::regclass AND pg_get_constraintdef(oid) LIKE '%REFERRAL_BONUS%')) LOOP
    EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', c.tbl, c.conname);
  END LOOP;
END $$;
ALTER TABLE fp.accounts
  ADD CONSTRAINT accounts_kind_check CHECK (kind IN ('CUSTOMER_CASA','MERCHANT_CASA','FP_FEE_INCOME',
    'BANK_FEE_INCOME','MARKETING_POOL','OPENING_EQUITY','DEMO_WALLET','DEMO_BILLER','DEMO_ISSUANCE')),
  ADD CONSTRAINT accounts_negative_check CHECK (allow_negative = (kind IN ('OPENING_EQUITY','DEMO_ISSUANCE')));
ALTER TABLE fp.journals
  ADD CONSTRAINT journals_kind_check CHECK (kind IN ('PAYMENT','VOID','REFUND','OPENING_BALANCE','POOL_FUNDING',
    'MERCHANT_REBATE','REFERRAL_BONUS','DEMO_CREDIT','WALLET_TRANSFER','BILL_PAYMENT'));
CREATE UNIQUE INDEX accounts_one_per_demo_system_kind ON fp.accounts(kind) WHERE kind IN ('DEMO_BILLER','DEMO_ISSUANCE');
INSERT INTO fp.accounts(kind, allow_negative) VALUES ('DEMO_BILLER', false), ('DEMO_ISSUANCE', true);

-- ── Wallet tables ──────────────────────────────────────────────────────────────────────────
CREATE TABLE fp.demo_wallets (
  auth_user_id uuid PRIMARY KEY REFERENCES fp.signup_profiles ON DELETE RESTRICT,
  account_id   uuid NOT NULL UNIQUE REFERENCES fp.accounts,
  -- The public "FingerPay ID". Random, so it reveals nothing about the owner (phone numbers are unverified PII).
  tag          text NOT NULL UNIQUE CHECK (tag ~ '^[2-9A-HJ-NP-Z]{8}$'),
  created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE fp.wallet_requests (
  request_id  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  requester   uuid NOT NULL REFERENCES fp.demo_wallets,
  payer       uuid NOT NULL REFERENCES fp.demo_wallets,
  client_key  uuid NOT NULL,
  amount      numeric(12,2) NOT NULL CHECK (amount > 0),
  status      text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PAID','DECLINED','CANCELLED')),
  journal_id  uuid UNIQUE REFERENCES fp.journals,
  created_at  timestamptz NOT NULL DEFAULT now(),
  resolved_at timestamptz,
  UNIQUE (requester, client_key),
  CHECK (requester <> payer),
  CHECK ((status = 'PAID') = (journal_id IS NOT NULL)),
  CHECK ((status = 'PENDING') = (resolved_at IS NULL))
);
CREATE INDEX wallet_requests_payer_idx ON fp.wallet_requests(payer) WHERE status = 'PENDING';
CREATE INDEX wallet_requests_requester_idx ON fp.wallet_requests(requester) WHERE status = 'PENDING';
CREATE TABLE fp.billers (
  code             text PRIMARY KEY CHECK (code ~ '^[a-z0-9-]{2,30}$'),
  name             text NOT NULL,
  category         text NOT NULL CHECK (category IN ('electricity','gas','internet','mobile')),
  reference_label  text NOT NULL,
  reference_digits smallint NOT NULL CHECK (reference_digits BETWEEN 6 AND 20),
  sort             smallint NOT NULL
);
INSERT INTO fp.billers VALUES
  ('lesco',     'LESCO',       'electricity', 'Reference number', 14, 1),
  ('k-electric','K-Electric',  'electricity', 'Account number',   13, 2),
  ('sngpl',     'Sui Northern Gas', 'gas',    'Consumer number',  11, 3),
  ('ssgc',      'Sui Southern Gas', 'gas',    'Customer number',  10, 4),
  ('ptcl',      'PTCL',        'internet',    'Account ID',       10, 5),
  ('jazz',      'Jazz',        'mobile',      'Mobile number',    11, 6),
  ('zong',      'Zong',        'mobile',      'Mobile number',    11, 7),
  ('telenor',   'Telenor',     'mobile',      'Mobile number',    11, 8),
  ('ufone',     'Ufone',       'mobile',      'Mobile number',    11, 9);
-- Only the last four digits are kept: the full reference can be a phone or account number.
CREATE TABLE fp.wallet_bill_payments (
  journal_id      uuid PRIMARY KEY REFERENCES fp.journals,
  auth_user_id    uuid NOT NULL REFERENCES fp.demo_wallets,
  biller_code     text NOT NULL REFERENCES fp.billers,
  reference_last4 text NOT NULL CHECK (reference_last4 ~ '^[0-9]{4}$')
);
CREATE TRIGGER wallet_bill_payments_append_only BEFORE UPDATE OR DELETE ON fp.wallet_bill_payments
  FOR EACH ROW EXECUTE FUNCTION fp.forbid_mutation();
CREATE TRIGGER wallet_bill_payments_no_truncate BEFORE TRUNCATE ON fp.wallet_bill_payments
  FOR EACH STATEMENT EXECUTE FUNCTION fp.forbid_mutation();

ALTER TABLE fp.demo_wallets ENABLE ROW LEVEL SECURITY;
ALTER TABLE fp.wallet_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE fp.billers ENABLE ROW LEVEL SECURITY;
ALTER TABLE fp.wallet_bill_payments ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON fp.demo_wallets, fp.wallet_requests, fp.billers, fp.wallet_bill_payments
  FROM PUBLIC, anon, authenticated, service_role, fp_app;

-- ── Internal helpers (never granted) ───────────────────────────────────────────────────────
CREATE FUNCTION fp.new_wallet_tag() RETURNS text
LANGUAGE sql VOLATILE SET search_path = '' AS $$
  SELECT string_agg(substr('23456789ABCDEFGHJKLMNPQRSTUVWXYZ', get_byte(r.b, i) % 32 + 1, 1), '')
  FROM (SELECT sha256(uuid_send(gen_random_uuid())) AS b) r, generate_series(0, 7) AS i
$$;

-- Opens the wallet and moves the one signup credit into it. Safe to repeat.
CREATE FUNCTION fp.open_demo_wallet(p_user uuid) RETURNS void
LANGUAGE plpgsql SET search_path = '' AS $$
DECLARE v_account uuid; v_credit numeric(12,2);
BEGIN
  PERFORM pg_advisory_xact_lock(hashtextextended('wallet:' || p_user, 0));
  IF EXISTS (SELECT 1 FROM fp.demo_wallets WHERE auth_user_id = p_user) THEN RETURN; END IF;
  SELECT amount_paisa / 100.0 INTO STRICT v_credit FROM fp.demo_signup_credits WHERE auth_user_id = p_user;
  INSERT INTO fp.accounts(kind) VALUES ('DEMO_WALLET') RETURNING account_id INTO v_account;
  INSERT INTO fp.demo_wallets(auth_user_id, account_id, tag) VALUES (p_user, v_account, fp.new_wallet_tag());
  PERFORM fp.post_journal('DEMO_CREDIT', 'demo-credit:' || p_user, 'wallet:' || p_user, '', jsonb_build_array(
    jsonb_build_object('account_id', fp.system_account('DEMO_ISSUANCE'), 'amount', -v_credit),
    jsonb_build_object('account_id', v_account, 'amount', v_credit)));
END $$;

-- Every debit of a demo wallet goes through here. The per-wallet lock makes a double tap wait for
-- the first one, so the repeat finds the finished journal instead of failing on its unique key.
CREATE FUNCTION fp.wallet_move(p_user uuid, p_kind text, p_key text, p_to uuid, p_amount numeric) RETURNS uuid
LANGUAGE plpgsql SET search_path = '' AS $$
DECLARE v_from uuid; v_amount numeric(12,2);
BEGIN
  PERFORM fp.check_amount(p_amount);
  v_amount := p_amount;
  PERFORM pg_advisory_xact_lock(hashtextextended('wallet:' || p_user, 0));
  SELECT account_id INTO v_from FROM fp.demo_wallets WHERE auth_user_id = p_user;
  IF v_from IS NULL THEN RAISE EXCEPTION 'no wallet' USING ERRCODE = 'FP404'; END IF;
  IF NOT EXISTS (SELECT 1 FROM fp.accounts WHERE account_id = p_to AND kind IN ('DEMO_WALLET','DEMO_BILLER')) THEN
    RAISE EXCEPTION 'demo money can only move to demo accounts' USING ERRCODE = 'FP403';
  END IF;
  RETURN fp.post_journal(p_kind, p_key, 'wallet:' || p_user, '', jsonb_build_array(
    jsonb_build_object('account_id', v_from, 'amount', -v_amount),
    jsonb_build_object('account_id', p_to, 'amount', v_amount)));
END $$;

-- Resolves a FingerPay ID typed by p_user to another person's wallet.
CREATE FUNCTION fp.wallet_by_tag(p_user uuid, p_tag text) RETURNS fp.demo_wallets
LANGUAGE plpgsql STABLE SET search_path = '' AS $$
DECLARE v fp.demo_wallets;
BEGIN
  IF NOT EXISTS (SELECT 1 FROM fp.demo_wallets WHERE auth_user_id = p_user) THEN
    RAISE EXCEPTION 'no wallet' USING ERRCODE = 'FP404';
  END IF;
  SELECT * INTO v FROM fp.demo_wallets WHERE tag = upper(p_tag);
  IF NOT FOUND THEN RAISE EXCEPTION 'No FingerPay wallet has that ID. Check it and try again.' USING ERRCODE = 'FP400'; END IF;
  IF v.auth_user_id = p_user THEN RAISE EXCEPTION 'That is your own FingerPay ID.' USING ERRCODE = 'FP400'; END IF;
  RETURN v;
END $$;

-- ── API ────────────────────────────────────────────────────────────────────────────────────
CREATE OR REPLACE FUNCTION fp.api_complete_signup(p_user uuid, p_type text, p_details bytea)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
BEGIN
  IF p_type IS NULL OR p_type NOT IN ('customer', 'merchant') THEN
    RAISE EXCEPTION USING ERRCODE = 'FP400', MESSAGE = 'Choose customer or merchant.';
  END IF;
  -- The primary key serializes retries and concurrent submissions; profile and credit commit together.
  INSERT INTO fp.signup_profiles(auth_user_id, account_type, details_enc)
    VALUES (p_user, p_type, p_details) ON CONFLICT (auth_user_id) DO NOTHING;
  IF (SELECT account_type FROM fp.signup_profiles WHERE auth_user_id = p_user) <> p_type THEN
    RAISE EXCEPTION USING ERRCODE = 'FP409', MESSAGE = 'This account already has a different account type.';
  END IF;
  INSERT INTO fp.demo_signup_credits(auth_user_id) VALUES (p_user) ON CONFLICT DO NOTHING;
  PERFORM fp.open_demo_wallet(p_user);
END $$;

-- Same first three columns as before, so an app version that predates this migration keeps working.
DROP FUNCTION fp.api_signup_wallet(uuid);
CREATE FUNCTION fp.api_signup_wallet(p_user uuid)
RETURNS TABLE (details_enc bytea, balance text, credited_at timestamptz, tag text, month_in text, month_out text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
  SELECT p.details_enc, a.balance::text, c.created_at, w.tag, m.money_in::text, m.money_out::text
  FROM fp.demo_wallets w
  JOIN fp.accounts a USING (account_id)
  JOIN fp.signup_profiles p USING (auth_user_id)
  JOIN fp.demo_signup_credits c USING (auth_user_id)
  CROSS JOIN LATERAL (
    SELECT coalesce(sum(e.amount) FILTER (WHERE e.amount > 0), 0)::numeric(12,2) AS money_in,
           coalesce(-sum(e.amount) FILTER (WHERE e.amount < 0), 0)::numeric(12,2) AS money_out
    FROM fp.journal_entries e WHERE e.account_id = w.account_id
      AND e.created_at >= fp.karachi_day_start(date_trunc('month', fp.karachi_today())::date)) m
  WHERE w.auth_user_id = p_user;
$$;

-- shortcut: newest 100 movements, add a cursor when a wallet outgrows that.
CREATE FUNCTION fp.api_wallet_activity(p_user uuid)
RETURNS TABLE (journal_id uuid, kind text, amount text, balance_after text, created_at timestamptz,
  party_id uuid, party_details bytea, party_tag text, biller text, reference_last4 text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
  SELECT j.journal_id, j.kind, e.amount::text, e.balance_after::text,
         CASE j.kind WHEN 'DEMO_CREDIT' THEN c.created_at ELSE e.created_at END,
         o.auth_user_id, o.details_enc, o.tag, b.name, bp.reference_last4
  FROM fp.demo_wallets w
  JOIN fp.demo_signup_credits c USING (auth_user_id)
  JOIN fp.journal_entries e ON e.account_id = w.account_id
  JOIN fp.journals j ON j.journal_id = e.journal_id
  LEFT JOIN LATERAL (
    SELECT ow.auth_user_id, op.details_enc, ow.tag FROM fp.journal_entries oe
    JOIN fp.demo_wallets ow ON ow.account_id = oe.account_id
    JOIN fp.signup_profiles op ON op.auth_user_id = ow.auth_user_id
    WHERE oe.journal_id = e.journal_id AND oe.account_id <> w.account_id LIMIT 1) o ON true
  LEFT JOIN fp.wallet_bill_payments bp ON bp.journal_id = e.journal_id
  LEFT JOIN fp.billers b ON b.code = bp.biller_code
  WHERE w.auth_user_id = p_user
  ORDER BY e.entry_id DESC LIMIT 100;
$$;

CREATE FUNCTION fp.api_wallet_lookup(p_user uuid, p_tag text)
RETURNS TABLE (party_id uuid, party_details bytea, party_tag text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
  SELECT w.auth_user_id, p.details_enc, w.tag
  FROM fp.wallet_by_tag(p_user, p_tag) w JOIN fp.signup_profiles p USING (auth_user_id);
$$;

CREATE FUNCTION fp.api_wallet_send(p_user uuid, p_key uuid, p_tag text, p_amount numeric) RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE v_to fp.demo_wallets := fp.wallet_by_tag(p_user, p_tag);
BEGIN
  IF p_key IS NULL THEN RAISE EXCEPTION 'missing payment key' USING ERRCODE = 'FP400'; END IF;
  RETURN fp.wallet_move(p_user, 'WALLET_TRANSFER', 'wallet:send:' || p_user || ':' || p_key, v_to.account_id, p_amount);
END $$;

CREATE FUNCTION fp.api_wallet_request(p_user uuid, p_key uuid, p_tag text, p_amount numeric) RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE v_payer fp.demo_wallets := fp.wallet_by_tag(p_user, p_tag); v_old fp.wallet_requests; v_id uuid;
BEGIN
  IF p_key IS NULL THEN RAISE EXCEPTION 'missing request key' USING ERRCODE = 'FP400'; END IF;
  PERFORM fp.check_amount(p_amount);
  PERFORM pg_advisory_xact_lock(hashtextextended('wallet:' || p_user, 0));
  SELECT * INTO v_old FROM fp.wallet_requests WHERE requester = p_user AND client_key = p_key;
  IF FOUND THEN
    IF v_old.payer <> v_payer.auth_user_id OR v_old.amount <> p_amount THEN
      RAISE EXCEPTION 'This request was already sent with different details.' USING ERRCODE = 'FP409';
    END IF;
    RETURN v_old.request_id;
  END IF;
  IF (SELECT count(*) FROM fp.wallet_requests WHERE requester = p_user AND status = 'PENDING') >= 20 THEN
    RAISE EXCEPTION 'You have 20 open requests. Cancel one before asking again.' USING ERRCODE = 'FP409';
  END IF;
  INSERT INTO fp.wallet_requests(requester, payer, client_key, amount)
  VALUES (p_user, v_payer.auth_user_id, p_key, p_amount) RETURNING request_id INTO v_id;
  RETURN v_id;
END $$;

CREATE FUNCTION fp.api_wallet_requests(p_user uuid)
RETURNS TABLE (request_id uuid, incoming boolean, amount text, created_at timestamptz,
  party_id uuid, party_details bytea, party_tag text)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
  SELECT r.request_id, r.payer = p_user, r.amount::text, r.created_at, o.auth_user_id, op.details_enc, o.tag
  FROM fp.wallet_requests r
  JOIN fp.demo_wallets o ON o.auth_user_id = CASE WHEN r.payer = p_user THEN r.requester ELSE r.payer END
  JOIN fp.signup_profiles op ON op.auth_user_id = o.auth_user_id
  WHERE r.status = 'PENDING' AND p_user IN (r.payer, r.requester)
  ORDER BY r.created_at DESC LIMIT 100;
$$;

CREATE FUNCTION fp.api_wallet_answer_request(p_user uuid, p_request uuid, p_action text) RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE v fp.wallet_requests; v_next text; v_journal uuid;
BEGIN
  v_next := CASE p_action WHEN 'pay' THEN 'PAID' WHEN 'decline' THEN 'DECLINED' WHEN 'cancel' THEN 'CANCELLED' END;
  IF v_next IS NULL THEN RAISE EXCEPTION 'unknown action' USING ERRCODE = 'FP400'; END IF;
  SELECT * INTO v FROM fp.wallet_requests WHERE request_id = p_request AND p_user IN (payer, requester) FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'no such request' USING ERRCODE = 'FP404'; END IF;
  IF p_user <> (CASE WHEN v_next = 'CANCELLED' THEN v.requester ELSE v.payer END) THEN
    RAISE EXCEPTION 'not yours to answer' USING ERRCODE = 'FP403';
  END IF;
  IF v.status = v_next THEN RETURN v.status; END IF;
  IF v.status <> 'PENDING' THEN RAISE EXCEPTION 'This request was already answered.' USING ERRCODE = 'FP409'; END IF;
  IF v_next = 'PAID' THEN
    v_journal := fp.wallet_move(p_user, 'WALLET_TRANSFER', 'wallet:request:' || v.request_id,
      (SELECT account_id FROM fp.demo_wallets WHERE auth_user_id = v.requester), v.amount);
  END IF;
  UPDATE fp.wallet_requests SET status = v_next, journal_id = v_journal, resolved_at = now() WHERE request_id = v.request_id;
  RETURN v_next;
END $$;

CREATE FUNCTION fp.api_wallet_billers()
RETURNS TABLE (code text, name text, category text, reference_label text, reference_digits smallint)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
  SELECT code, name, category, reference_label, reference_digits FROM fp.billers ORDER BY sort;
$$;

CREATE FUNCTION fp.api_wallet_pay_bill(p_user uuid, p_key uuid, p_biller text, p_reference text, p_amount numeric) RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE v fp.billers; v_journal uuid; v_paid fp.wallet_bill_payments;
BEGIN
  IF p_key IS NULL THEN RAISE EXCEPTION 'missing payment key' USING ERRCODE = 'FP400'; END IF;
  SELECT * INTO v FROM fp.billers WHERE code = p_biller;
  IF NOT FOUND THEN RAISE EXCEPTION 'Choose a biller from the list.' USING ERRCODE = 'FP400'; END IF;
  IF p_reference IS NULL OR p_reference !~ ('^[0-9]{' || v.reference_digits || '}$')
     OR (v.category = 'mobile' AND p_reference !~ '^03') THEN
    RAISE EXCEPTION '% must be % digits%.', v.reference_label, v.reference_digits,
      CASE WHEN v.category = 'mobile' THEN ' starting with 03' ELSE '' END USING ERRCODE = 'FP400';
  END IF;
  v_journal := fp.wallet_move(p_user, 'BILL_PAYMENT', 'wallet:bill:' || p_user || ':' || p_key,
    fp.system_account('DEMO_BILLER'), p_amount);
  INSERT INTO fp.wallet_bill_payments(journal_id, auth_user_id, biller_code, reference_last4)
  VALUES (v_journal, p_user, v.code, right(p_reference, 4)) ON CONFLICT (journal_id) DO NOTHING;
  SELECT * INTO v_paid FROM fp.wallet_bill_payments WHERE journal_id = v_journal;
  IF v_paid.biller_code <> v.code OR v_paid.reference_last4 <> right(p_reference, 4) THEN
    RAISE EXCEPTION 'This payment was already made with different details.' USING ERRCODE = 'FP409';
  END IF;
  RETURN v_journal;
END $$;

-- Existing demo accounts get their wallet and the PKR 200 they already hold.
DO $$ DECLARE r record; BEGIN
  FOR r IN SELECT auth_user_id FROM fp.demo_signup_credits ORDER BY created_at, auth_user_id LOOP
    PERFORM fp.open_demo_wallet(r.auth_user_id);
  END LOOP;
END $$;

REVOKE ALL ON FUNCTION fp.new_wallet_tag(), fp.open_demo_wallet(uuid), fp.wallet_move(uuid, text, text, uuid, numeric),
  fp.wallet_by_tag(uuid, text), fp.api_signup_wallet(uuid), fp.api_wallet_activity(uuid), fp.api_wallet_lookup(uuid, text),
  fp.api_wallet_send(uuid, uuid, text, numeric), fp.api_wallet_request(uuid, uuid, text, numeric), fp.api_wallet_requests(uuid),
  fp.api_wallet_answer_request(uuid, uuid, text), fp.api_wallet_billers(), fp.api_wallet_pay_bill(uuid, uuid, text, text, numeric)
  FROM PUBLIC, anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION fp.api_signup_wallet(uuid), fp.api_wallet_activity(uuid), fp.api_wallet_lookup(uuid, text),
  fp.api_wallet_send(uuid, uuid, text, numeric), fp.api_wallet_request(uuid, uuid, text, numeric), fp.api_wallet_requests(uuid),
  fp.api_wallet_answer_request(uuid, uuid, text), fp.api_wallet_billers(), fp.api_wallet_pay_bill(uuid, uuid, text, text, numeric)
  TO fp_app;
COMMIT;
