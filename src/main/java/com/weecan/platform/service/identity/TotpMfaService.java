package com.weecan.platform.service.identity;

import com.weecan.platform.dao.identity.IdentityQueries;


import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** ثبت‌نام و تأیید TOTP را مدیریت می‌کند و secret MFA را با رمزنگاری محافظت می‌کند. */
public final class TotpMfaService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final IdentityQueries queries;
    private final TransactionTemplate transaction;
    private final SecretKeySpec encryptionKey;

    public TotpMfaService(JdbcTemplate jdbc, String encodedEncryptionKey) {
        this(new IdentityQueries(jdbc), encodedEncryptionKey, null);
    }

    public TotpMfaService(IdentityQueries queries, String encodedEncryptionKey,
            PlatformTransactionManager transactionManager) {
        this.queries = queries;
        this.transaction = transactionManager == null ? null : new TransactionTemplate(transactionManager);
        if (encodedEncryptionKey == null || encodedEncryptionKey.isBlank()) {
            this.encryptionKey = null;
        } else {
            byte[] key = Base64.getDecoder().decode(encodedEncryptionKey);
            if (key.length != 32) {
                throw new IllegalStateException("IDENTITY_MFA_ENCRYPTION_KEY must decode to 32 bytes");
            }
            this.encryptionKey = new SecretKeySpec(key, "AES");
        }
    }

    public boolean isAvailable() {
        return encryptionKey != null;
    }

    public boolean isEnabled(java.util.UUID userId) {
        Number count = (Number) queries.scalar("SELECT COUNT(*) FROM identity_mfa WHERE user_id = ? AND enabled = TRUE",
                userId.toString());
        return count.longValue() > 0;
    }

    public String beginEnrollment(java.util.UUID userId, String username) {
        requireKey();
        byte[] secret = new byte[20];
        RANDOM.nextBytes(secret);
        Encrypted encrypted = encrypt(secret);
        inTransaction(() -> queries.update("""
                INSERT INTO identity_mfa (user_id, secret_nonce, secret_ciphertext, enabled, pending_until, confirmed_at)
                VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP(6) + INTERVAL 10 MINUTE, NULL)
                ON DUPLICATE KEY UPDATE secret_nonce = IF(enabled = FALSE, VALUES(secret_nonce), secret_nonce),
                    secret_ciphertext = IF(enabled = FALSE, VALUES(secret_ciphertext), secret_ciphertext),
                    pending_until = IF(enabled = FALSE, VALUES(pending_until), pending_until),
                    confirmed_at = IF(enabled = FALSE, NULL, confirmed_at),
                    last_used_step = IF(enabled = FALSE, NULL, last_used_step)
                """, userId.toString(), encrypted.nonce(), encrypted.ciphertext()));
        if (isEnabled(userId)) {
            throw new IllegalStateException("MFA is already enabled");
        }
        String encodedSecret = base32(secret);
        String label = URLEncoder.encode("Business Platform:" + username, StandardCharsets.UTF_8);
        return "otpauth://totp/" + label + "?secret=" + encodedSecret
                + "&issuer=Business%20Platform&algorithm=SHA1&digits=6&period=30";
    }

    public boolean confirm(java.util.UUID userId, String code) {
        return inTransaction(() -> {
        Pending pending = queries.rows("""
                SELECT secret_nonce, secret_ciphertext, last_used_step FROM identity_mfa
                WHERE user_id = ? AND enabled = FALSE AND pending_until > CURRENT_TIMESTAMP(6)
                """, userId.toString()).stream().findFirst().map(row -> new Pending((byte[]) row[0],
                (byte[]) row[1], row[2] == null ? null : ((Number) row[2]).longValue())).orElse(null);
        long matchingStep = pending == null ? -1 : matchingStep(decrypt(pending.nonce(), pending.ciphertext()), code);
        if (matchingStep < 0 || (pending.lastUsedStep() != null && matchingStep <= pending.lastUsedStep())) {
            return false;
        }
        return queries.update("""
                UPDATE identity_mfa SET enabled = TRUE, pending_until = NULL, confirmed_at = CURRENT_TIMESTAMP(6),
                    last_used_step = ?
                WHERE user_id = ? AND enabled = FALSE AND pending_until > CURRENT_TIMESTAMP(6)
                  AND (last_used_step IS NULL OR last_used_step < ?)
                """, matchingStep, userId.toString(), matchingStep) == 1;
        });
    }

    public boolean verifyEnabled(java.util.UUID userId, String code) {
        if (!isAvailable()) {
            return false;
        }
        return inTransaction(() -> {
        Pending secret = queries.rows("""
                SELECT secret_nonce, secret_ciphertext, last_used_step FROM identity_mfa WHERE user_id = ? AND enabled = TRUE
                """, userId.toString()).stream().findFirst().map(row -> new Pending((byte[]) row[0],
                (byte[]) row[1], row[2] == null ? null : ((Number) row[2]).longValue())).orElse(null);
        if (secret == null) {
            return false;
        }
        long matchingStep = matchingStep(decrypt(secret.nonce(), secret.ciphertext()), code);
        if (matchingStep < 0 || (secret.lastUsedStep() != null && matchingStep <= secret.lastUsedStep())) {
            return false;
        }
        return queries.update("""
                UPDATE identity_mfa SET last_used_step = ?
                WHERE user_id = ? AND enabled = TRUE AND (last_used_step IS NULL OR last_used_step < ?)
                """, matchingStep, userId.toString(), matchingStep) == 1;
        });
    }

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        return transaction == null ? work.get() : transaction.execute(status -> work.get());
    }

    private long matchingStep(byte[] secret, String code) {
        if (code == null || !code.matches("[0-9]{6}")) {
            return -1;
        }
        long counter = Instant.now().getEpochSecond() / 30;
        byte[] supplied = code.getBytes(StandardCharsets.US_ASCII);
        for (long offset = -1; offset <= 1; offset++) {
            if (MessageDigest.isEqual(supplied, totp(secret, counter + offset).getBytes(StandardCharsets.US_ASCII))) {
                return counter + offset;
            }
        }
        return -1;
    }

    private static String totp(byte[] secret, long counter) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret, "HmacSHA1"));
            byte[] digest = mac.doFinal(java.nio.ByteBuffer.allocate(Long.BYTES).putLong(counter).array());
            int offset = digest[digest.length - 1] & 0x0f;
            int binary = ((digest[offset] & 0x7f) << 24) | ((digest[offset + 1] & 0xff) << 16)
                    | ((digest[offset + 2] & 0xff) << 8) | (digest[offset + 3] & 0xff);
            return String.format(java.util.Locale.ROOT, "%06d", binary % 1_000_000);
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private Encrypted encrypt(byte[] secret) {
        try {
            byte[] nonce = new byte[12];
            RANDOM.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(128, nonce));
            return new Encrypted(nonce, cipher.doFinal(secret));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("MFA secret encryption failed", failure);
        }
    }

    private byte[] decrypt(byte[] nonce, byte[] ciphertext) {
        requireKey();
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey, new GCMParameterSpec(128, nonce));
            return cipher.doFinal(ciphertext);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("MFA secret decryption failed", failure);
        }
    }

    private void requireKey() {
        if (encryptionKey == null) {
            throw new IllegalStateException("MFA encryption key is not configured");
        }
    }

    private static String base32(byte[] bytes) {
        final char[] alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
        StringBuilder output = new StringBuilder();
        int buffer = 0;
        int bits = 0;
        for (byte value : bytes) {
            buffer = (buffer << 8) | (value & 0xff);
            bits += 8;
            while (bits >= 5) {
                output.append(alphabet[(buffer >> (bits - 5)) & 31]);
                bits -= 5;
            }
        }
        if (bits > 0) {
            output.append(alphabet[(buffer << (5 - bits)) & 31]);
        }
        return output.toString();
    }

    private record Pending(byte[] nonce, byte[] ciphertext, Long lastUsedStep) { }
    private record Encrypted(byte[] nonce, byte[] ciphertext) { }
}
