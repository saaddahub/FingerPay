-- Find a demo wallet by mobile number or email as well as by FingerPay ID.
-- Emails are confirmed at signup. Mobile numbers are not verified, so a number claimed by more than one
-- wallet is refused instead of guessing who should get the money.
BEGIN;
SET LOCAL lock_timeout = '5s';

-- HMAC of the normalized number (SPEC §4.3), written by the server; the number itself stays encrypted in the profile.
ALTER TABLE fp.demo_wallets ADD COLUMN phone_idx bytea CHECK (octet_length(phone_idx) = 32);
CREATE INDEX demo_wallets_phone_idx ON fp.demo_wallets(phone_idx);

-- Only the server can compute the HMAC, so it fills the column when the owner's wallet is read. A repeat changes nothing.
CREATE FUNCTION fp.api_wallet_index_phone(p_user uuid, p_phone_idx bytea) RETURNS void
LANGUAGE sql SECURITY DEFINER SET search_path = '' AS $$
  UPDATE fp.demo_wallets SET phone_idx = p_phone_idx
  WHERE auth_user_id = p_user AND phone_idx IS DISTINCT FROM p_phone_idx;
$$;

-- Give either the phone index or the email, never both.
CREATE FUNCTION fp.api_wallet_find(p_user uuid, p_phone_idx bytea, p_email text)
RETURNS TABLE (party_id uuid, party_details bytea, party_tag text)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = '' AS $$
DECLARE v_ids uuid[];
BEGIN
  IF num_nonnulls(p_phone_idx, p_email) <> 1 THEN
    RAISE EXCEPTION 'give a phone or an email' USING ERRCODE = 'FP400';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM fp.demo_wallets WHERE auth_user_id = p_user) THEN
    RAISE EXCEPTION 'no wallet' USING ERRCODE = 'FP404';
  END IF;
  IF p_phone_idx IS NOT NULL THEN
    SELECT array_agg(w.auth_user_id) INTO v_ids FROM fp.demo_wallets w WHERE w.phone_idx = p_phone_idx;
  ELSE
    SELECT array_agg(w.auth_user_id) INTO v_ids FROM auth.users u JOIN fp.demo_wallets w ON w.auth_user_id = u.id
    WHERE u.email = lower(trim(p_email)) AND u.email_confirmed_at IS NOT NULL;
  END IF;
  IF v_ids IS NULL THEN
    RAISE EXCEPTION 'No FingerPay wallet uses that %.', CASE WHEN p_email IS NULL THEN 'number' ELSE 'email' END USING ERRCODE = 'FP400';
  ELSIF cardinality(v_ids) > 1 THEN
    RAISE EXCEPTION 'More than one wallet uses that number. Ask for their email or FingerPay ID.' USING ERRCODE = 'FP400';
  ELSIF v_ids[1] = p_user THEN
    RAISE EXCEPTION 'That is your own %.', CASE WHEN p_email IS NULL THEN 'number' ELSE 'email' END USING ERRCODE = 'FP400';
  END IF;
  RETURN QUERY SELECT w.auth_user_id, p.details_enc, w.tag
    FROM fp.demo_wallets w JOIN fp.signup_profiles p USING (auth_user_id) WHERE w.auth_user_id = v_ids[1];
END $$;

REVOKE ALL ON FUNCTION fp.api_wallet_index_phone(uuid, bytea), fp.api_wallet_find(uuid, bytea, text)
  FROM PUBLIC, anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION fp.api_wallet_index_phone(uuid, bytea), fp.api_wallet_find(uuid, bytea, text) TO fp_app;
COMMIT;
