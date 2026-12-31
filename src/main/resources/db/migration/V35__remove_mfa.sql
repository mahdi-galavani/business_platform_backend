-- Two-step verification (MFA) is not part of the product; remove its schema remnants.
DROP TABLE IF EXISTS identity_mfa;

ALTER TABLE auth_session
    DROP COLUMN mfa_verified;
